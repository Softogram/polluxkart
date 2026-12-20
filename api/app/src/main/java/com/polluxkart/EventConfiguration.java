package com.polluxkart;

import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.scheduling.annotation.AsyncConfigurer;

/** Runs listeners on Spring Boot's background threads, and logs the ones that fail. */
@Configuration(proxyBeanMethods = false)
class EventConfiguration implements AsyncConfigurer {

  private static final Logger LOG = LoggerFactory.getLogger(EventConfiguration.class);

  private final BeanFactory beans;

  EventConfiguration(BeanFactory beans) {
    this.beans = beans;
  }

  @Override
  public Executor getAsyncExecutor() {
    return beans.getBean(
        TaskExecutionAutoConfiguration.APPLICATION_TASK_EXECUTOR_BEAN_NAME, Executor.class);
  }

  /** Only a warning, because it is tried again. {@link EventRetry} reports the ones it gives up. */
  @Override
  public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
    return (failure, method, event) -> {
      var listener = AnnotatedElementUtils.findMergedAnnotation(method, EventListener.class);
      LOG.atWarn()
          .setCause(failure)
          .addKeyValue("event", "listener_failed")
          .addKeyValue("listener", listener == null ? method.getName() : listener.id())
          .log("listener failed");
    };
  }
}
