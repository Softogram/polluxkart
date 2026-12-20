package com.polluxkart;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.modulith.core.ApplicationModules;

/**
 * Services stay independent. Every rule is checked three ways: the real code follows it, a small
 * service that breaks it is refused, and a small service that follows it is accepted.
 */
class ServiceBoundariesTest {

  private static final String GOOD = "boundaryfixtures.good";
  private static final String BAD = "boundaryfixtures.bad";

  /** For each rule, the fixtures that break it. */
  private static final Map<BoundaryRule, List<String>> BROKEN_BY =
      Map.ofEntries(
          entry(BoundaryRule.CONTRACTS_USE_NO_FRAMEWORK, List.of("ExposesTheFramework")),
          entry(BoundaryRule.CONTRACTS_HIDE_INTERNALS, List.of("ExposesAnEntity")),
          entry(BoundaryRule.SHARED_DEPENDS_ON_NO_SERVICE, List.of("KnowsAService")),
          entry(BoundaryRule.ENTITIES_LIVE_IN_PERSISTENCE, List.of("EntityInTheWrongPlace")),
          entry(BoundaryRule.CONTROLLERS_LIVE_IN_WEB, List.of("ControllerInTheWrongPlace")),
          entry(BoundaryRule.CONTROLLERS_DO_NOT_TOUCH_PERSISTENCE, List.of("SkipsTheService")),
          entry(
              BoundaryRule.CONTROLLERS_DO_NOT_EXPOSE_ENTITIES,
              List.of("ReturnsAnEntity", "AcceptsAnEntity")),
          entry(
              BoundaryRule.SETTINGS_ARE_CHECKED_AT_STARTUP,
              List.of("SettingsWithoutValidation", "SettingsWithAnotherName")),
          entry(
              BoundaryRule.CONTROLLERS_OPEN_NO_TRANSACTION,
              List.of("OpensATransaction", "IsATransaction")),
          entry(
              BoundaryRule.NOTHING_PRINTS_PAST_THE_LOGGER,
              List.of("PrintsALine", "PrintsAStackTrace")),
          entry(
              BoundaryRule.NO_OTHER_WEBSITE_IS_LET_IN,
              List.of("LetsAnotherWebsiteIn", "LetsEveryWebsiteIn")),
          entry(BoundaryRule.REPEATED_WORK_IS_A_JOB, List.of("RunsByItself")),
          entry(
              BoundaryRule.THE_TIME_COMES_FROM_THE_CLOCK,
              List.of("AsksTheComputer", "AsksTheComputerForMillis")),
          entry(
              BoundaryRule.ROWS_ARE_READ_AS_A_LIST,
              List.of("KeepsAConnection.first", "KeepsAConnection.second")),
          entry(
              BoundaryRule.WORK_THAT_FOLLOWS_IS_NEVER_LOST,
              List.of("ListensInsideTheChange", "ForgetsOnARestart", "ListensByAnotherRoad")),
          entry(
              BoundaryRule.LISTENERS_HAVE_A_LASTING_ID,
              List.of("ListensWithoutAnId", "ListensWithATakenId.second")));

  @Test
  void theRealServicesUseOnlyWhatTheyMay() {
    ApplicationModules.of(PolluxKartApplication.class).verify();
  }

  @Test
  void usingAnotherServicesPrivateCodeIsRefused() {
    assertThat(violationsIn(BAD))
        .anySatisfy(
            message -> assertThat(message).contains("'beta'", "'alpha'", "Thief", "Secret"));
  }

  @Test
  void usingAServiceThatWasNotDeclaredIsRefused() {
    assertThat(violationsIn(BAD))
        .anySatisfy(message -> assertThat(message).contains("'gamma'", "'alpha :: api'", "Uninvited"));
  }

  @Test
  void servicesThatFollowTheRulesAreAccepted() {
    assertThat(modulesIn(GOOD).stream().map(module -> module.getIdentifier().toString()))
        .containsExactlyInAnyOrder("shared", "alpha", "beta");
    assertThatCode(() -> modulesIn(GOOD).verify()).doesNotThrowAnyException();
  }

  @ParameterizedTest
  @MethodSource("rules")
  void theRealCodeFollowsTheRule(BoundaryRule rule) {
    var classes =
        new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("com.polluxkart");
    // A service that is still empty has nothing to check yet, and that is fine here.
    rule.in("com.polluxkart").allowEmptyShould(true).check(classes);
  }

  @ParameterizedTest
  @MethodSource("rules")
  void codeThatBreaksTheRuleIsRefused(BoundaryRule rule) {
    var problems = rule.in(BAD).evaluate(classesIn(BAD)).getFailureReport().getDetails();

    assertThat(BROKEN_BY).as("every rule needs a fixture that breaks it").containsKey(rule);
    for (String offender : BROKEN_BY.get(rule)) {
      assertThat(problems).anySatisfy(problem -> assertThat(problem).contains(offender));
    }
  }

  @ParameterizedTest
  @MethodSource("rules")
  void codeThatFollowsTheRuleIsAccepted(BoundaryRule rule) {
    // Fails if the rule matched nothing, so a rule cannot pass by never looking at anything.
    rule.in(GOOD).allowEmptyShould(false).check(classesIn(GOOD));
  }

  private static BoundaryRule[] rules() {
    return BoundaryRule.values();
  }

  private static List<String> violationsIn(String root) {
    return modulesIn(root).detectViolations().getMessages();
  }

  /** Fixtures are test classes, which Spring Modulith skips unless told to look. */
  private static ApplicationModules modulesIn(String root) {
    ImportOption everything = location -> true;
    return ApplicationModules.of(root, everything);
  }

  private static JavaClasses classesIn(String root) {
    return new ClassFileImporter().importPackages(root);
  }
}
