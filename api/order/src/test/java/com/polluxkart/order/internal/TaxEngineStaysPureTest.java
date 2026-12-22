package com.polluxkart.order.internal;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The tax engine is one pure calculation in whole numbers: it may use plain Java, the shared kernel's
 * {@code Money} and {@code IndianState}, and its own types, and nothing else. No database, no clock, no
 * framework, and no fractions: no {@code double}, {@code float} or {@code BigDecimal}, and no call to a
 * method that takes or gives one, such as {@code Math.round}.
 */
class TaxEngineStaysPureTest {

  private static final List<Class<?>> ENGINE =
      List.of(
          TaxEngine.class,
          GstRate.class,
          Supply.class,
          PricedLine.class,
          TaxedLine.class,
          TaxedOrder.class);

  /**
   * The quote's sums (#131) take what other services answered, so they are not plain Java alone, but they never touch
   * a fraction or a clock either.
   */
  private static final List<Class<?>> QUOTE =
      List.of(Pricing.class, Quote.class, Charge.class, DeliveryFeeRule.class, CashRule.class);

  private static final DescribedPredicate<JavaClass> THE_QUOTE =
      DescribedPredicate.describe(
          "the sums of the quote",
          type ->
              QUOTE.stream()
                  .map(Class::getName)
                  .anyMatch(name -> type.getName().equals(name) || type.getName().startsWith(name + "$")));

  /** The engine's classes, and the classes that the compiler makes inside them, such as for a switch. */
  private static final DescribedPredicate<JavaClass> THE_ENGINE =
      DescribedPredicate.describe(
          "the tax engine",
          type ->
              ENGINE.stream()
                  .map(Class::getName)
                  .anyMatch(name -> type.getName().equals(name) || type.getName().startsWith(name + "$")));

  private static final DescribedPredicate<JavaClass> ANY = DescribedPredicate.alwaysTrue();

  private static final Set<String> FRACTIONS =
      Set.of("double", "float", "java.lang.Double", "java.lang.Float", "java.math.BigDecimal");

  private static final JavaClasses ORDER =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("com.polluxkart.order.internal");

  @Test
  void findsTheWholeEngine() {
    assertThat(ORDER.stream().filter(THE_ENGINE).map(JavaClass::reflect))
        .as("a rule over classes that it never found would pass by testing nothing")
        .containsAll(ENGINE);
  }

  @Test
  void usesOnlyPlainJavaAndTheSharedKernel() {
    onlyPlainJava(THE_ENGINE).check(ORDER);
  }

  @Test
  void neverReadsAClock() {
    noClock(THE_ENGINE).check(ORDER);
  }

  @Test
  void neverWorksWithFractions() {
    noFractions(THE_ENGINE).check(ORDER);
  }

  @Test
  void theSumsOfTheQuoteNeverWorkWithFractionsOrAClock() {
    assertThat(ORDER.stream().filter(THE_QUOTE).map(JavaClass::reflect)).containsAll(QUOTE);
    noFractions(THE_QUOTE).check(ORDER);
    noClock(THE_QUOTE).check(ORDER);
  }

  @Test
  void eachRuleRefusesWhatItIsAbout() {
    assertThat(noFractions(ANY).evaluate(imported(RoundsWithADouble.class)).hasViolation())
        .as("Math.round(double)")
        .isTrue();
    assertThat(noFractions(ANY).evaluate(imported(KeepsADouble.class)).hasViolation())
        .as("a field of type double")
        .isTrue();
    assertThat(onlyPlainJava(ANY).evaluate(imported(UsesBigDecimal.class)).hasViolation())
        .as("BigDecimal")
        .isTrue();
    assertThat(noClock(ANY).evaluate(imported(ReadsTheClock.class)).hasViolation())
        .as("Instant.now()")
        .isTrue();
    assertThat(noClock(ANY).evaluate(imported(ReadsTheSystemClock.class)).hasViolation())
        .as("System.currentTimeMillis()")
        .isTrue();
    assertThat(noFractions(ANY).evaluate(imported(StaysWhole.class)).hasViolation())
        .as("whole numbers only")
        .isFalse();
    assertThat(noClock(ANY).evaluate(imported(StaysWhole.class)).hasViolation()).isFalse();
  }

  private static ArchRule onlyPlainJava(DescribedPredicate<JavaClass> which) {
    return classes()
        .that(which)
        .should()
        .onlyDependOnClassesThat()
        .resideInAnyPackage(
            "java.lang..", "java.util..", "com.polluxkart.shared", "com.polluxkart.order.internal");
  }

  private static ArchRule noClock(DescribedPredicate<JavaClass> which) {
    return noClasses()
        .that(which)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("java.time..", "java.sql..", "org.springframework..", "jakarta..")
        .orShould()
        .dependOnClassesThat()
        .belongToAnyOf(System.class, Thread.class, Runtime.class);
  }

  private static ArchRule noFractions(DescribedPredicate<JavaClass> which) {
    return noClasses().that(which).should(touchAFraction());
  }

  private static ArchCondition<JavaClass> touchAFraction() {
    return new ArchCondition<>("work with a double, a float or a BigDecimal") {
      @Override
      public void check(JavaClass type, ConditionEvents events) {
        type.getFields().stream()
            .filter(field -> FRACTIONS.contains(field.getRawType().getName()))
            .forEach(
                field -> events.add(SimpleConditionEvent.satisfied(field, field.getFullName())));
        for (JavaCodeUnit unit : type.getCodeUnits()) {
          if (touches(unit.getRawReturnType(), unit.getRawParameterTypes())) {
            events.add(SimpleConditionEvent.satisfied(unit, unit.getFullName()));
          }
        }
        type.getMethodCallsFromSelf().stream()
            .filter(
                call ->
                    touches(
                        call.getTarget().getRawReturnType(),
                        call.getTarget().getRawParameterTypes()))
            .forEach(
                call -> events.add(SimpleConditionEvent.satisfied(call, call.getDescription())));
      }
    };
  }

  private static boolean touches(JavaClass result, List<JavaClass> parameters) {
    return FRACTIONS.contains(result.getName())
        || parameters.stream().anyMatch(parameter -> FRACTIONS.contains(parameter.getName()));
  }

  private static JavaClasses imported(Class<?> type) {
    return new ClassFileImporter().importClasses(type);
  }

  /** Rounds with a double, which the rule about fractions must refuse. */
  static final class RoundsWithADouble {
    static long taxable(long amount, int rate) {
      return Math.round(amount * 10_000.0 / (10_000 + rate));
    }
  }

  /** Keeps a double, which the rule about fractions must refuse. */
  static final class KeepsADouble {
    double rate;
  }

  /** Works in BigDecimal, which only plain Java and the shared kernel must refuse. */
  static final class UsesBigDecimal {
    static long taxable(long amount) {
      return BigDecimal.valueOf(amount).longValueExact();
    }
  }

  /** Reads the clock, which the rule about clocks must refuse. */
  static final class ReadsTheClock {
    static long now() {
      return Instant.now().getEpochSecond();
    }
  }

  /** Reads the clock of the system, which the rule about clocks must refuse. */
  static final class ReadsTheSystemClock {
    static long now() {
      return System.currentTimeMillis();
    }
  }

  /** Stays in whole numbers, which every rule must let through. */
  static final class StaysWhole {
    static long taxable(long amount, int rate) {
      return Math.multiplyExact(amount, 10_000L) / (10_000 + rate);
    }
  }
}
