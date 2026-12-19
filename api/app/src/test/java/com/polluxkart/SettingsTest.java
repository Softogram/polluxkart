package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/**
 * Starts the real program with the settings in {@code .env.example}, given the way a server gives them:
 * as environment variables. Each test then spoils one of them.
 */
@ExtendWith(OutputCaptureExtension.class)
class SettingsTest {

  private static final Path EXAMPLE = Path.of("../../.env.example");

  private final Map<String, Object> settings = new HashMap<>();

  @BeforeEach
  void readTheExample() throws IOException {
    settings.putAll(example());
  }

  @Test
  void startsWithTheExampleSettings() {
    try (var shop = start()) {
      var database = shop.getBean(DatabaseSettings.class);

      assertThat(shop.getBean(SiteSettings.class).publicUrl())
          .isEqualTo(settings.get("POLLUXKART_SITE_PUBLIC_URL"));
      assertThat(database.url()).isEqualTo(settings.get("POLLUXKART_DATABASE_URL"));
      assertThat(database.appPassword().reveal())
          .isEqualTo(settings.get("POLLUXKART_DATABASE_APP_PASSWORD"));
      assertThat(database.migratorPassword().reveal())
          .isEqualTo(settings.get("POLLUXKART_DATABASE_MIGRATOR_PASSWORD"));
      assertThat(database.toString()).doesNotContain(database.appPassword().reveal());
    }
  }

  @ParameterizedTest
  @MethodSource("names")
  void doesNotStartWithoutASetting(String name, CapturedOutput output) {
    settings.remove(name);

    assertRefusedNaming(name, output);
  }

  @ParameterizedTest
  @MethodSource("names")
  void doesNotStartWithABlankSetting(String name, CapturedOutput output) {
    settings.put(name, "  ");

    assertRefusedNaming(name, output);
  }

  @Test
  void namesEverySettingThatIsMissing(CapturedOutput output) {
    settings.keySet().removeIf(name -> name.startsWith("POLLUXKART_DATABASE"));

    assertRefusedNaming("POLLUXKART_DATABASE_URL", output);
    assertThat(output)
        .contains("POLLUXKART_DATABASE_APP_PASSWORD", "POLLUXKART_DATABASE_MIGRATOR_PASSWORD")
        .contains(".env.example");
  }

  @ParameterizedTest
  @CsvSource({
    "POLLUXKART_SITE_PUBLIC_URL,       polluxkart.com",
    "POLLUXKART_SITE_PUBLIC_URL,       http://polluxkart.com",
    "POLLUXKART_SITE_PUBLIC_URL,       https://polluxkart.com/",
    "POLLUXKART_SITE_PUBLIC_URL,       https://pollux kart.com",
    "POLLUXKART_DATABASE_URL,          postgres://pk_app:hunter2@db.example/polluxkart",
    "POLLUXKART_DATABASE_URL,          jdbc:postgresql://db.example/polluxkart?password=hunter2"
  })
  void doesNotStartWithAWrongValueAndNeverPrintsIt(
      String name, String value, CapturedOutput output) {
    settings.put(name, value);

    assertRefusedNaming(name, output);
    assertThat(output).doesNotContain(value).doesNotContain("hunter2");
  }

  @Test
  void neverPrintsASecret(CapturedOutput output) {
    settings.put("POLLUXKART_DATABASE_APP_PASSWORD", "hunter2");
    start().close();
    settings.remove("POLLUXKART_DATABASE_URL");
    assertRefusedNaming("POLLUXKART_DATABASE_URL", output);

    assertThat(output).doesNotContain("hunter2");
  }

  @Test
  void theExampleListsEverySettingAndNothingElse() throws IOException {
    var inTheProgram =
        new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("com.polluxkart").stream()
                .filter(type -> type.isAnnotatedWith(ConfigurationProperties.class))
                .map(JavaClass::reflect)
                .flatMap(
                    type ->
                        Arrays.stream(type.getRecordComponents())
                            .map(
                                setting ->
                                    type.getAnnotation(ConfigurationProperties.class).value()
                                        + "."
                                        + setting.getName()))
                .map(SettingsFailureAnalyzer::variableName)
                .toList();

    assertThat(example().keySet()).containsExactlyInAnyOrderElementsOf(inTheProgram);
  }

  @Test
  void runsInUtcWhateverTheMachineIsSetTo() {
    TimeZone before = TimeZone.getDefault();
    try {
      TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
      PolluxKartApplication.main(new String[] {"--spring.main.web-application-type=none"});

      assertThat(TimeZone.getDefault().getID()).isEqualTo("UTC");
    } finally {
      TimeZone.setDefault(before);
    }
  }

  private void assertRefusedNaming(String name, CapturedOutput output) {
    assertThatThrownBy(this::start).isInstanceOf(Exception.class);
    assertThat(output).contains(name);
  }

  private static Set<String> names() throws IOException {
    return example().keySet();
  }

  private ConfigurableApplicationContext start() {
    var environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            new SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, settings));
    return new SpringApplicationBuilder(PolluxKartApplication.class)
        .environment(environment)
        .web(WebApplicationType.NONE)
        // Only the program's own file, without the values the other tests use.
        .run("--spring.config.location=classpath:/application.yml");
  }

  private static Map<String, String> example() throws IOException {
    var lines = new Properties();
    lines.load(new StringReader(Files.readString(EXAMPLE)));
    var values = new HashMap<String, String>();
    lines.forEach((name, value) -> values.put((String) name, (String) value));
    return values;
  }
}
