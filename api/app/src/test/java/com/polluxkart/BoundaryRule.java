package com.polluxkart;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaType;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.GeneralCodingRules;
import jakarta.persistence.Entity;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.validation.annotation.Validated;

/**
 * The rules about what may go where inside a service. Spring Modulith already checks which service may
 * use which, so nothing here repeats that.
 *
 * <p>Each rule takes the root package, so the same rule runs on the real code and on the fixtures.
 */
enum BoundaryRule {
  CONTRACTS_USE_NO_FRAMEWORK(
      root ->
          noClasses()
              .that()
              .resideInAPackage(root + ".*.api..")
              .and()
              .doNotHaveSimpleName("package-info")
              .should()
              .dependOnClassesThat()
              .resideInAnyPackage(
                  "jakarta.persistence..",
                  "jakarta.servlet..",
                  "org.hibernate..",
                  "org.springframework..")
              .because("another server must be able to read a contract without our frameworks")),

  CONTRACTS_HIDE_INTERNALS(
      root ->
          noClasses()
              .that()
              .resideInAPackage(root + ".*.api..")
              .should()
              .dependOnClassesThat()
              .resideInAPackage(root + ".*.internal..")
              .because("what is inside a service never leaves it, database entities above all")),

  SHARED_DEPENDS_ON_NO_SERVICE(
      root ->
          noClasses()
              .that()
              .resideInAPackage(root + ".shared..")
              .should()
              .dependOnClassesThat()
              .resideInAnyPackage(root + ".*.api..", root + ".*.internal..")
              .because("every service depends on shared, so shared can depend on none of them")),

  ENTITIES_LIVE_IN_PERSISTENCE(
      root ->
          classes()
              .that()
              .areAnnotatedWith(Entity.class)
              .should()
              .resideInAPackage(root + ".*.internal.persistence..")),

  CONTROLLERS_LIVE_IN_WEB(
      root ->
          classes()
              .that()
              .areMetaAnnotatedWith(Controller.class)
              .and()
              // The program itself answers for no service, or for all of them: the health check, the last
              // error page, and a shopper's copy of their data, which every service has a part of.
              .resideOutsideOfPackage(root)
              .should()
              .resideInAPackage(root + ".*.internal.web..")),

  CONTROLLERS_DO_NOT_TOUCH_PERSISTENCE(
      root ->
          noClasses()
              .that()
              .resideInAPackage(root + ".*.internal.web..")
              .should()
              .dependOnClassesThat()
              .resideInAPackage(root + ".*.internal.persistence..")
              .because("a controller asks the service, which knows the rules")),

  CONTROLLERS_DO_NOT_EXPOSE_ENTITIES(
      root ->
          methods()
              .that()
              .areDeclaredInClassesThat()
              .areMetaAnnotatedWith(Controller.class)
              .should(haveNoEntityInTheirSignature())
              .because("a shopper must never read, or overwrite, a database column by accident")),

  SETTINGS_ARE_CHECKED_AT_STARTUP(
      root ->
          classes()
              .that()
              .areAnnotatedWith(ConfigurationProperties.class)
              .should(beCheckedAtStartup())
              .because(
                  "without @Validated the checks are silently skipped, and only names that start with"
                      + " polluxkart are kept out of the startup message")),

  CONTROLLERS_OPEN_NO_TRANSACTION(
      root ->
          classes()
              .that()
              .areMetaAnnotatedWith(Controller.class)
              .should(openNoTransaction())
              .because("a transaction belongs to the service method that makes the change")),

  NOTHING_PRINTS_PAST_THE_LOGGER(
      root ->
          noClasses()
              .that()
              .resideInAPackage(root + "..")
              .should(GeneralCodingRules.ACCESS_STANDARD_STREAMS)
              .because("a printed line is not JSON, and carries no request id")),

  NO_OTHER_WEBSITE_IS_LET_IN(
      root ->
          noClasses()
              .that()
              .resideInAPackage(root + "..")
              .should()
              .dependOnClassesThat()
              .haveNameMatching("org\\.springframework\\..*\\.(CrossOrigin|Cors[A-Za-z]*)")
              .because(
                  "pages and API share one address, so a CORS setting could only let strangers read"
                      + " our answers")),

  REPEATED_WORK_IS_A_JOB(
      root ->
          noClasses()
              .that()
              .resideInAPackage(root + "..")
              .should()
              .dependOnClassesThat()
              .haveNameMatching("org\\.springframework\\.scheduling\\.annotation\\.Scheduled(s)?")
              .because(
                  "a method with @Scheduled runs on every server at once and leaves no log line, so"
                      + " provide a Job")),

  THE_TIME_COMES_FROM_THE_CLOCK(
      root ->
          noClasses()
              .that()
              .resideInAPackage(root + "..")
              .should()
              .callMethodWhere(asksTheComputerForTheTime())
              .because("a test can move the Clock bean, and cannot move the computer's time")),

  ROWS_ARE_READ_AS_A_LIST(
      root ->
          noClasses()
              .that()
              .resideInAPackage(root + "..")
              .should()
              .callMethodWhere(streamsFromTheDatabase())
              .because(
                  "a stream keeps its connection until it is closed, and ten forgotten ones stop the"
                      + " shop, so use list()")),

  WORK_THAT_FOLLOWS_IS_NEVER_LOST(
      root ->
          noMethods()
              .that()
              .areDeclaredInClassesThat()
              .resideInAPackage(root + "..")
              .should()
              .beAnnotatedWith(EventListener.class)
              .orShould()
              .beAnnotatedWith(TransactionalEventListener.class)
              .orShould()
              .beAnnotatedWith(Async.class)
              .because(
                  "a restart would lose it, so publish an event and listen with"
                      + " @ApplicationModuleListener")),

  LISTENERS_HAVE_A_LASTING_ID(
      root ->
          methods()
              .that()
              .areAnnotatedWith(ApplicationModuleListener.class)
              .should(haveAnIdOfTheirOwn())
              .because(
                  "an event that waits finds its listener by this id, also after a release that renames"
                      + " the class"));

  private final Function<String, ArchRule> rule;

  private static DescribedPredicate<JavaMethodCall> asksTheComputerForTheTime() {
    return DescribedPredicate.describe(
        "the target asks the computer for the time",
        call -> {
          String owner = call.getTargetOwner().getName();
          String method = call.getName();
          boolean givenAClock =
              call.getTarget().getRawParameterTypes().stream()
                  .anyMatch(type -> type.isEquivalentTo(Clock.class));
          return owner.startsWith("java.time.") && method.equals("now") && !givenAClock
              || owner.equals("java.lang.System") && method.equals("currentTimeMillis");
        });
  }

  private static DescribedPredicate<JavaMethodCall> streamsFromTheDatabase() {
    return DescribedPredicate.describe(
        "the target streams rows from the database",
        call ->
            call.getTargetOwner().getName().startsWith("org.springframework.jdbc.core.")
                && call.getTarget().getRawReturnType().isEquivalentTo(Stream.class));
  }

  BoundaryRule(Function<String, ArchRule> rule) {
    this.rule = rule;
  }

  ArchRule in(String rootPackage) {
    return rule.apply(rootPackage);
  }

  private static ArchCondition<JavaMethod> haveAnIdOfTheirOwn() {
    return new ArchCondition<>("have an id of their own, such as order.confirmation_email") {
      private final Map<String, JavaMethod> taken = new HashMap<>();

      @Override
      public void check(JavaMethod method, ConditionEvents events) {
        String id = method.getAnnotationOfType(ApplicationModuleListener.class).id();
        if (!id.matches("[a-z]+\\.[a-z0-9_]+")) {
          events.add(
              SimpleConditionEvent.violated(
                  method, "%s has the id '%s'".formatted(method.getFullName(), id)));
        }
        JavaMethod other = taken.putIfAbsent(id, method);
        if (other != null) {
          events.add(
              SimpleConditionEvent.violated(
                  method,
                  "%s has the same id as %s"
                      .formatted(method.getFullName(), other.getFullName())));
        }
      }
    };
  }

  private static ArchCondition<JavaMethod> haveNoEntityInTheirSignature() {
    return new ArchCondition<>("have no entity in their signature") {
      @Override
      public void check(JavaMethod method, ConditionEvents events) {
        // Looks inside generic types too, so List<SomeEntity> is found.
        Stream.concat(Stream.of(method.getReturnType()), method.getParameterTypes().stream())
            .map(JavaType::getAllInvolvedRawTypes)
            .flatMap(types -> types.stream())
            .filter(type -> type.isAnnotatedWith(Entity.class))
            .distinct()
            .forEach(
                entity ->
                    events.add(
                        SimpleConditionEvent.violated(
                            method, method.getFullName() + " exposes " + entity.getName())));
      }
    };
  }

  private static ArchCondition<JavaClass> beCheckedAtStartup() {
    return new ArchCondition<>("be @Validated and named polluxkart.something") {
      @Override
      public void check(JavaClass settings, ConditionEvents events) {
        String group = settings.getAnnotationOfType(ConfigurationProperties.class).value();
        if (!settings.isAnnotatedWith(Validated.class) || !group.startsWith("polluxkart.")) {
          events.add(
              SimpleConditionEvent.violated(
                  settings, settings.getName() + " holds settings that are not checked"));
        }
      }
    };
  }

  private static ArchCondition<JavaClass> openNoTransaction() {
    return new ArchCondition<>("open no transaction") {
      @Override
      public void check(JavaClass controller, ConditionEvents events) {
        boolean onClass = controller.isMetaAnnotatedWith(Transactional.class);
        boolean onMethod =
            controller.getMethods().stream()
                .anyMatch(method -> method.isMetaAnnotatedWith(Transactional.class));
        if (onClass || onMethod) {
          events.add(
              SimpleConditionEvent.violated(
                  controller, controller.getName() + " is marked @Transactional"));
        }
      }
    };
  }
}
