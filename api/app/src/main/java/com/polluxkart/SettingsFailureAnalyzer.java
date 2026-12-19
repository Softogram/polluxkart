package com.polluxkart;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationPropertiesBindException;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.validation.FieldError;

/**
 * Explains which of our settings stopped the program from starting. Spring Boot's own explanation prints
 * the value it refused, and a mistyped database address can have a password in it, so this one never does.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
class SettingsFailureAnalyzer
    extends AbstractFailureAnalyzer<ConfigurationPropertiesBindException> {

  @Override
  protected FailureAnalysis analyze(
      Throwable rootFailure, ConfigurationPropertiesBindException cause) {
    String group = cause.getAnnotation().value();
    if (!group.startsWith("polluxkart.")) {
      return null;
    }
    var problems = new ArrayList<String>();
    var invalid = findCause(cause, BindValidationException.class);
    if (invalid != null) {
      for (var error : invalid.getValidationErrors()) {
        if (error instanceof FieldError field) {
          String reason =
              field.getRejectedValue() == null ? "is missing" : field.getDefaultMessage();
          problems.add(variableName(group + "." + field.getField()) + " " + reason);
        }
      }
    } else {
      var unreadable = findCause(cause, BindException.class);
      problems.add(variableName(nameOf(unreadable)) + " is blank or cannot be read");
    }
    return new FailureAnalysis(
        "These settings are wrong:\n\n    " + String.join("\n    ", sorted(problems)),
        "Set them as environment variables. The file .env.example lists every setting and explains it.",
        cause);
  }

  private static List<String> sorted(List<String> problems) {
    return problems.stream().sorted().toList();
  }

  private static String nameOf(BindException unreadable) {
    ConfigurationPropertyName name = unreadable.getName();
    var property = unreadable.getProperty();
    return (property == null ? name : property.getName()).toString();
  }

  /** {@code polluxkart.site.publicUrl} is set with {@code POLLUXKART_SITE_PUBLIC_URL}. */
  static String variableName(String property) {
    return property
        .replaceAll("([a-z])([A-Z])", "$1_$2")
        .replace('.', '_')
        .replace('-', '_')
        .toUpperCase(Locale.ROOT);
  }
}
