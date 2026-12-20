package com.polluxkart;

import java.util.Map;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;

/** Keeps the request id on work that a request hands to another thread. */
@Configuration(proxyBeanMethods = false)
class LoggingConfiguration {

  /** Spring Boot applies this to its background threads, where listeners to events also run. */
  @Bean
  TaskDecorator keepLogFields() {
    return work -> {
      Map<String, String> fields = MDC.getCopyOfContextMap();
      return () -> {
        Map<String, String> before = MDC.getCopyOfContextMap();
        replaceWith(fields);
        try {
          work.run();
        } finally {
          replaceWith(before);
        }
      };
    };
  }

  private static void replaceWith(Map<String, String> fields) {
    if (fields == null) {
      MDC.clear();
    } else {
      MDC.setContextMap(fields);
    }
  }
}
