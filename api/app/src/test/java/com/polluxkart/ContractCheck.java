package com.polluxkart;

import com.polluxkart.shared.ErrorCode;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.recursive.comparison.RecursiveComparisonConfiguration;
import org.assertj.core.api.recursive.comparison.RecursiveComparisonDifferenceCalculator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Finds what could not cross a network in the contracts, which are the {@code api} packages. It sends a
 * sample of every argument, result, event and error code through JSON and back. JSON only stands in for
 * the network: what survives it also survives gRPC.
 */
final class ContractCheck {

  private static final Set<Class<?>> SIMPLE_TYPES =
      Set.of(
          String.class,
          boolean.class,
          Boolean.class,
          int.class,
          Integer.class,
          long.class,
          Long.class,
          Instant.class,
          LocalDate.class,
          UUID.class);

  private final JsonMapper json = JsonMapper.builder().build();
  private final ContractSamples samples;
  private final Map<Class<?>, Boolean> canCross = new HashMap<>();
  private final Set<String> crossings = new LinkedHashSet<>();
  private final Set<String> problems = new LinkedHashSet<>();

  ContractCheck(String rootPackage, ContractSamples samples) {
    this(rootPackage, samples, new ClassFileImporter());
  }

  private ContractCheck(String rootPackage, ContractSamples samples, ClassFileImporter classes) {
    this.samples = samples;
    classes.importPackages(rootPackage).stream()
        .filter(type -> type.getPackageName().matches(".+\\.api(\\..+)?"))
        .filter(type -> !type.getSimpleName().equals("package-info") && !type.isAnonymousClass())
        .sorted(Comparator.comparing(JavaClass::getName))
        .map(JavaClass::reflect)
        .forEach(this::check);
  }

  static ContractCheck ofTheRealServices() {
    return new ContractCheck(
        "com.polluxkart",
        ContractSamples.forTheRealServices(),
        new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests()));
  }

  List<String> problems() {
    return List.copyOf(problems);
  }

  /** Everything that was sent through JSON and back. */
  Set<String> crossings() {
    return crossings;
  }

  private void check(Class<?> type) {
    if (type.isRecord() || type.isEnum()) {
      isAllowed(type, type.getSimpleName());
    } else if (type.isInterface() && type.getSimpleName().endsWith("Api")) {
      for (Method method : type.getMethods()) {
        if (!Modifier.isStatic(method.getModifiers())) {
          check(method, type.getSimpleName() + "." + method.getName());
        }
      }
    } else {
      problems.add(
          type.getSimpleName() + " must be an interface whose name ends in Api, a record or an enum");
    }
  }

  private void check(Method method, String name) {
    Type[] arguments = method.getGenericParameterTypes();
    for (int i = 0; i < arguments.length; i++) {
      sendIfAllowed(arguments[i], "%s, argument %d".formatted(name, i + 1));
    }
    if (method.getReturnType() != void.class) {
      sendIfAllowed(method.getGenericReturnType(), name + ", result");
    }
  }

  private void sendIfAllowed(Type type, String name) {
    if (isAllowed(type, name)) {
      send(type, name);
    }
  }

  private boolean isAllowed(Type type, String name) {
    if (type instanceof ParameterizedType generic) {
      Type[] of = generic.getActualTypeArguments();
      if (generic.getRawType() == List.class) {
        return isAllowed(of[0], name);
      }
      if (generic.getRawType() == Map.class && of[0] == String.class) {
        return isAllowed(of[1], name);
      }
    } else if (type instanceof Class<?> simple) {
      if (SIMPLE_TYPES.contains(simple)) {
        return true;
      }
      if ((simple.isRecord() || simple.isEnum()) && !isFromAFramework(simple)) {
        return isAllowedOfOurs(simple);
      }
    }
    problems.add("%s uses %s, which may not be in a contract".formatted(name, type.getTypeName()));
    return false;
  }

  private static boolean isFromAFramework(Class<?> type) {
    return List.of("java.", "jakarta.", "org.", "tools.", "com.fasterxml.").stream()
        .anyMatch(type.getName()::startsWith);
  }

  /** Looks inside one of our own records or enums, once, and sends it on its own. */
  private boolean isAllowedOfOurs(Class<?> type) {
    if (canCross.putIfAbsent(type, true) != null) {
      return canCross.get(type);
    }
    boolean allowed = true;
    if (type.isRecord()) {
      for (RecordComponent component : type.getRecordComponents()) {
        allowed &=
            isAllowed(
                component.getGenericType(), type.getSimpleName() + "." + component.getName());
      }
    }
    canCross.put(type, allowed);
    if (allowed) {
      send(type, type.getSimpleName());
      checkNothingIsAlwaysEmpty(type);
      checkCodesAreDifferent(type);
    }
    return allowed;
  }

  private void send(Type type, String name) {
    crossings.add(name);
    try {
      var javaType = json.constructType(type);
      for (Object sent : samplesOf(type)) {
        Object received =
            json.readerFor(javaType).readValue(json.writerFor(javaType).writeValueAsString(sent));
        // The second comparison looks at every field, even when a record has its own equals.
        var differences =
            new RecursiveComparisonDifferenceCalculator()
                .determineDifferences(received, sent, new RecursiveComparisonConfiguration());
        if (!sent.equals(received) || !differences.isEmpty()) {
          problems.add(
              "%s changed on the way: sent %s, received %s, fields that differ: %s"
                  .formatted(
                      name,
                      sent,
                      received,
                      differences.stream().map(found -> found.getDecomposedPath()).toList()));
        }
      }
    } catch (JacksonException e) {
      problems.add("%s cannot be sent: %s".formatted(name, e.getOriginalMessage()));
    }
  }

  private List<Object> samplesOf(Type type) {
    try {
      return samples.of(type);
    } catch (ContractSamples.Refused e) {
      problems.add(e.getMessage());
      return List.of();
    }
  }

  private void checkNothingIsAlwaysEmpty(Class<?> type) {
    List<Object> all = samplesOf(type);
    if (!type.isRecord() || all.isEmpty()) {
      return;
    }
    for (RecordComponent component : type.getRecordComponents()) {
      if (all.stream().allMatch(sample -> isEmpty(read(component, sample)))) {
        problems.add(
            "%s.%s is empty in every sample, so losing it would go unnoticed"
                .formatted(type.getSimpleName(), component.getName()));
      }
    }
  }

  private static boolean isEmpty(Object value) {
    return value == null
        || value.equals(false)
        || value.equals("")
        || value instanceof Number number && number.longValue() == 0
        || value instanceof Collection<?> values && values.isEmpty()
        || value instanceof Map<?, ?> values && values.isEmpty();
  }

  private static Object read(RecordComponent component, Object sample) {
    try {
      component.getAccessor().setAccessible(true);
      return component.getAccessor().invoke(sample);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("cannot read " + component, e);
    }
  }

  /** On another server only the code arrives, so it has to lead back to one error. */
  private void checkCodesAreDifferent(Class<?> type) {
    if (type.isEnum() && ErrorCode.class.isAssignableFrom(type)) {
      var seen = new HashSet<String>();
      for (Object constant : type.getEnumConstants()) {
        String code = ((ErrorCode) constant).code();
        if (!seen.add(code)) {
          problems.add(
              "%s uses the code %s more than once".formatted(type.getSimpleName(), code));
        }
      }
    }
  }
}
