package com.polluxkart;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * Remembers what the program asks the database, for tests that a page with many products takes no more
 * questions than one with few.
 */
public final class Statements implements BeanPostProcessor {

  private final List<String> asked = new CopyOnWriteArrayList<>();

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
