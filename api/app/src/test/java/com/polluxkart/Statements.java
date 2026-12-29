package com.polluxkart;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * Remembers what the program asks the database, for tests that a page with many products takes no more
 * questions than one with few.
 */
public final class Statements implements BeanPostProcessor {

  private final List<String> asked = new CopyOnWriteArrayList<>();
  private final AtomicReference<Between> between = new AtomicReference<>();

  private record Between(String text, Runnable first) {}

  /**
   * How many of them this causes that name one of these schemas, such as "catalog". What listeners ask meanwhile, on
   * threads of their own, does not count.
   */
  public long causedBy(Runnable work, String... schemas) {
    asked.clear();
    work.run();
    return asked.stream()
        .filter(sql -> List.of(schemas).stream().anyMatch(schema -> sql.contains(schema + ".")))
        .count();
  }

  /**
   * Runs {@code work}, and {@code first} once, on the thread of the program, just before the program prepares the
   * first statement that holds {@code text}. So a test can change the database between two queries of one
   * transaction; {@code first} commits only on a thread of its own.
   *
   * @return whether {@code first} ran
   */
  public boolean between(String text, Runnable first, Runnable work) {
    Between waiting = new Between(text, first);
    between.set(waiting);
    boolean unused;
    try {
      work.run();
    } finally {
      unused = between.compareAndSet(waiting, null);
    }
    return !unused;
  }

  @Override
  public Object postProcessAfterInitialization(Object bean, String name) {
    return bean instanceof DataSource database ? watched(DataSource.class, database) : bean;
  }

  private <T> T watched(Class<T> type, T real) {
    Object proxy =
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (self, method, arguments) -> {
              if (method.getName().equals("prepareStatement")
                  && !ListenerThreads.isOne(Thread.currentThread().getName())) {
                asked.add((String) arguments[0]);
              }
              if (method.getName().equals("prepareStatement")) {
                Between waiting = between.get();
                if (waiting != null
                    && ((String) arguments[0]).contains(waiting.text())
                    && between.compareAndSet(waiting, null)) {
                  waiting.first().run();
                }
              }
              try {
                Object answer = method.invoke(real, arguments);
                return answer instanceof Connection connection
                    ? watched(Connection.class, connection)
                    : answer;
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            });
    return type.cast(proxy);
  }
}
