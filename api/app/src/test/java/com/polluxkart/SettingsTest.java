package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.catalog.internal.WebsiteSettings;
import com.polluxkart.identity.internal.IdentitySettings;
import com.polluxkart.identity.internal.google.GoogleSettings;
import com.polluxkart.invoice.internal.InvoiceSettings;
import com.polluxkart.media.internal.MediaSettings;
import com.polluxkart.notification.internal.NotificationSettings;
import com.polluxkart.notification.internal.SiteSettings;
import com.polluxkart.shared.OurShop;
import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.payment.internal.razorpay.RazorpaySettings;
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
import java.util.TimeZone;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Starts the real program with its settings given the way a server gives them: as environment variables.
 * Each test then spoils one of them.
 */
@ExtendWith(OutputCaptureExtension.class)
class SettingsTest {

  private static final Path EXAMPLE = Path.of("../../.env.example");

  /** Made up, but shaped as a live key: written in two parts, so that no scan of the repository takes it for one. */
  private static final String LIVE_KEY_ID = "rzp_live_" + "MADE".repeat(4);

  /** Made up, but shaped as the address of a project in Sentry's EU region. Nothing in this class sends a report. */
  private static final String SENTRY = "https://" + "0123456789abcdef".repeat(2) + "@o1.ingest.de.sentry.io/2";

  private final Map<String, Object> settings = new HashMap<>();

  /** What the running shop gets. The password that can change tables is deliberately not part of it. */
  @BeforeEach
  void giveTheShopWhatItNeeds() {
    settings.put("POLLUXKART_SITE_PUBLIC_URL", "https://shop.test");
    settings.put("POLLUXKART_DATABASE_URL", TestDatabase.shared());
    settings.put("POLLUXKART_DATABASE_APP_PASSWORD", TestDatabase.APP_PASSWORD);
    settings.put("POLLUXKART_LIMITS_REQUESTS_PER_MINUTE", "600");
    settings.put("POLLUXKART_GOOGLE_CLIENT_ID", "the-shop");
    settings.put("POLLUXKART_GOOGLE_CLIENT_SECRET", "made-up-secret-of-the-shop");
    settings.put("POLLUXKART_NOTIFICATION_TRANSPORT", "ses://ap-south-1/123456789012/bounces");
    settings.put("POLLUXKART_NOTIFICATION_SENDER", "shop@polluxkart.test");
    settings.put("POLLUXKART_NOTIFICATION_CONTENT_KEY", "made-up-key-of-more-than-32-characters");
    settings.put("POLLUXKART_IDENTITY_AUTHENTICATOR_KEY", "another-made-up-key-of-32-characters");
    settings.put("POLLUXKART_MEDIA_STORE", "s3://ap-south-1/pictures-of-the-shop");
    settings.put("POLLUXKART_MEDIA_ADDRESS", "https://media.shop.test");
    settings.put("POLLUXKART_INVOICE_STORE", "s3://ap-south-1/invoices-of-the-shop");
    settings.put("POLLUXKART_WEBSITE_ADDRESS", "http://web:3000");
    settings.put("POLLUXKART_WEBSITE_SECRET", "made-up-secret-of-the-website-32");
    settings.put("POLLUXKART_RAZORPAY_MODE", "test");
    settings.put("POLLUXKART_RAZORPAY_KEY_ID", RazorpayStandIn.KEY_ID);
    settings.put("POLLUXKART_RAZORPAY_KEY_SECRET", RazorpayStandIn.KEY_SECRET);
    settings.put("POLLUXKART_RAZORPAY_WEBHOOK_SECRET", RazorpayStandIn.WEBHOOK_SECRET);
    settings.put("POLLUXKART_SENTRY_SEND", "false");
  }

  @Test
  void startsAndWorksAsTheRoleThatCannotChangeTables() {
    try (var shop = start()) {
      assertThat(shop.getBean(SiteSettings.class).publicUrl()).isEqualTo("https://shop.test");
      assertThat(
              shop.getBean(JdbcTemplate.class).queryForObject("SELECT current_user", String.class))
          .isEqualTo("pk_app");
    }
  }

  /** On the real server, this setting is the address of shop.json. */
  @Test
  void theShopsOwnAddressIsAcceptedAsThePublicAddress() throws IOException {
    settings.putAll(example());
    settings.put("POLLUXKART_SITE_PUBLIC_URL", OurShop.ADDRESS);

    try (var context = start(EverySetting.class)) {
      assertThat(context.getBean(SiteSettings.class).publicUrl()).isEqualTo(OurShop.ADDRESS);
    }
  }

  @Test
  void everyExampleValueIsAccepted() throws IOException {
    settings.putAll(example());

    try (var context = start(EverySetting.class)) {
      assertThat(context.getBean(DatabaseSettings.class).appPassword().reveal())
          .isEqualTo(settings.get("POLLUXKART_DATABASE_APP_PASSWORD"));
      assertThat(context.getBean(MigratorSettings.class).migratorPassword().reveal())
          .isEqualTo(settings.get("POLLUXKART_DATABASE_MIGRATOR_PASSWORD"));
    }
  }

  @Test
  void theMigrateCommandNeedsItsOwnPassword(CapturedOutput output) {
    assertThatThrownBy(() -> start(MigrateCommand.class)).isInstanceOf(Exception.class);

    assertThat(output).contains("POLLUXKART_DATABASE_MIGRATOR_PASSWORD is missing");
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
        .contains("POLLUXKART_DATABASE_APP_PASSWORD")
        .contains(".env.example");
  }

  @ParameterizedTest
  @CsvSource({
    "POLLUXKART_SITE_PUBLIC_URL,       shop.test",
    "POLLUXKART_SITE_PUBLIC_URL,       http://shop.test",
    "POLLUXKART_SITE_PUBLIC_URL,       https://shop.test/",
    "POLLUXKART_SITE_PUBLIC_URL,       https://shop test.com",
    "POLLUXKART_DATABASE_URL,          postgres://pk_app:hunter2@db.example/polluxkart",
    "POLLUXKART_DATABASE_URL,          jdbc:postgresql://db.example/polluxkart?password=hunter2",
    "POLLUXKART_LIMITS_REQUESTS_PER_MINUTE, -987654321",
    "POLLUXKART_RETURNS_DAYS,              -987654321",
    "POLLUXKART_RETURNS_DAYS,              987654321",
    "POLLUXKART_GSTR1_LARGE_SALE_ABOVE_RUPEES, -987654321",
    "POLLUXKART_GSTR1_LARGE_SALE_ABOVE_RUPEES, 987654321",
    "POLLUXKART_GOOGLE_TOKEN_ADDRESS,      http://accounts.google.example/token",
    "POLLUXKART_GOOGLE_ISSUER,             accounts.google.example",
    "POLLUXKART_NOTIFICATION_TRANSPORT,    ses:ap-somewhere-9",
    "POLLUXKART_NOTIFICATION_TRANSPORT,    ses://Mumbai/123456789012/bounces",
    "POLLUXKART_NOTIFICATION_TRANSPORT,    ses://eu-west-1",
    "POLLUXKART_NOTIFICATION_TRANSPORT,    ses://eu-west-1/bounces",
    "POLLUXKART_NOTIFICATION_TRANSPORT,    smtp://mail.example",
    "POLLUXKART_NOTIFICATION_TRANSPORT,    smtp://shop:hunter2@mail.example:25",
    "POLLUXKART_NOTIFICATION_TRANSPORT,    https://mail.example:443",
    "POLLUXKART_NOTIFICATION_SENDER,       Our shop <shop@polluxkart.test>",
    "POLLUXKART_NOTIFICATION_CONTENT_KEY,  hunter2-is-only-31-letters-long",
    "POLLUXKART_IDENTITY_AUTHENTICATOR_KEY, hunter2-is-only-31-letters-long",
    "POLLUXKART_MEDIA_STORE,               pictures-of-the-shop",
    "POLLUXKART_MEDIA_STORE,               s3://pictures-of-the-shop",
    "POLLUXKART_MEDIA_STORE,               s3://Mumbai/pictures-of-the-shop",
    "POLLUXKART_MEDIA_STORE,               https://pictures.example",
    "POLLUXKART_INVOICE_STORE,             s3://invoices-of-the-shop",
    "POLLUXKART_INVOICE_STORE,             https://invoices.example",
    "POLLUXKART_MEDIA_ADDRESS,             media.shop.example",
    "POLLUXKART_MEDIA_ADDRESS,             http://media.shop.example",
    "POLLUXKART_MEDIA_ADDRESS,             https://media.shop.example/",
    "POLLUXKART_WEBSITE_ADDRESS,           website:3000",
    "POLLUXKART_WEBSITE_ADDRESS,           http://web:3000/internal",
    "POLLUXKART_RAZORPAY_MODE,             production",
    "POLLUXKART_RAZORPAY_MODE,             LIVE",
    "POLLUXKART_RAZORPAY_KEY_ID,           rzp_StandInOnly000",
    "POLLUXKART_RAZORPAY_KEY_ID,           rzp_test_hunter2!",
    "POLLUXKART_RAZORPAY_KEY_ID,           rzp_test_short",
    "POLLUXKART_RAZORPAY_ADDRESS,          http://api.razorpay.example",
    "POLLUXKART_RAZORPAY_ADDRESS,          https://api.razorpay.com/v1",
    "POLLUXKART_RAZORPAY_ADDRESS,          https://hunter2@api.razorpay.com",
    "POLLUXKART_RAZORPAY_CONNECT_WITHIN,   0s",
    "POLLUXKART_RAZORPAY_CONNECT_WITHIN,   6s",
    "POLLUXKART_RAZORPAY_ANSWER_WITHIN,    500ms",
    "POLLUXKART_RAZORPAY_ANSWER_WITHIN,    21s",
    "POLLUXKART_RAZORPAY_WEBHOOK_SECRET,   hunter2-only-15",
    "POLLUXKART_SENTRY_SEND,               hunter2",
  })
  void doesNotStartWithAWrongValueAndNeverPrintsIt(
      String name, String value, CapturedOutput output) {
    settings.put(name, value);

    assertRefusedNaming(name, output);
    assertThat(output).doesNotContain(value).doesNotContain("hunter2");
  }

  /** The key of the stand-in, which takes no money, would leave a live shop unable to take any. */
  @Test
  void aLiveShopRefusesATestKey(CapturedOutput output) {
    settings.put("POLLUXKART_RAZORPAY_MODE", "live");
    settings.put("POLLUXKART_RAZORPAY_KEY_ID", "rzp_test_StandInOnly000");

    assertRefusedNaming("POLLUXKART_RAZORPAY_KEY_ID", output);
    assertThat(output).contains("must begin with rzp_live_").doesNotContain("StandInOnly");
  }

  @Test
  void aLiveShopAsksRazorpayItselfAndNoStandIn(CapturedOutput output) {
    settings.put("POLLUXKART_RAZORPAY_MODE", "live");
    settings.put("POLLUXKART_RAZORPAY_KEY_ID", LIVE_KEY_ID);
    settings.put("POLLUXKART_RAZORPAY_ADDRESS", "https://razorpay.stand-in.example");

    assertRefusedNaming("POLLUXKART_RAZORPAY_ADDRESS", output);
    assertThat(output).doesNotContain("POLLUXKART_RAZORPAY_KEY_ID");
  }

  @Test
  void anyOtherShopRefusesALiveKey(CapturedOutput output) {
    settings.put("POLLUXKART_RAZORPAY_KEY_ID", LIVE_KEY_ID);

    assertRefusedNaming("POLLUXKART_RAZORPAY_KEY_ID", output);
    assertThat(output).doesNotContain(LIVE_KEY_ID);
  }

  @Test
  void aLiveShopWithALiveKeyStartsAndHidesItsSecret() {
    settings.put("POLLUXKART_RAZORPAY_MODE", "live");
    settings.put("POLLUXKART_RAZORPAY_KEY_ID", LIVE_KEY_ID);

    try (var shop = start()) {
      var razorpay = shop.getBean(RazorpaySettings.class);
      assertThat(razorpay.address()).isEqualTo("https://api.razorpay.com");
      assertThat(razorpay.toString()).contains("[secret]").doesNotContain(RazorpayStandIn.KEY_SECRET);
    }
  }

  /** P1 of #140: one secret that leaks must not open both doors. */
  @Test
  void theWebhookSecretIsNotTheKeySecret(CapturedOutput output) {
    settings.put("POLLUXKART_RAZORPAY_WEBHOOK_SECRET", RazorpayStandIn.KEY_SECRET);

    assertRefusedNaming("POLLUXKART_RAZORPAY_WEBHOOK_SECRET", output);
    assertThat(output).contains("differ from POLLUXKART_RAZORPAY_KEY_SECRET").doesNotContain(RazorpayStandIn.KEY_SECRET);
  }

  /** P1 and P2 of #140: 16 characters are enough, and neither secret ever prints. */
  @Test
  void aWebhookSecretOfSixteenCharactersStartsAndPrintsAsAMask() {
    settings.put("POLLUXKART_RAZORPAY_WEBHOOK_SECRET", "sixteen-letters!");

    try (var shop = start()) {
      var razorpay = shop.getBean(RazorpaySettings.class);
      assertThat(razorpay.webhookSecret().reveal()).isEqualTo("sixteen-letters!");
      assertThat(razorpay.toString()).doesNotContain("sixteen-letters!", RazorpayStandIn.KEY_SECRET);
    }
  }

  /** On a real server. A shop that nobody hears from when it breaks must not look like one that works. */
  @ParameterizedTest
  @ValueSource(strings = {"staging", "production"})
  void reportsOfErrorsNeedAnAddressWhenTheyAreOn(String environment, CapturedOutput output) {
    reportErrors(environment, SENTRY);
    try (var context = start(OnlySentry.class)) {
      assertThat(context.getBean(SentrySettings.class).send()).isTrue();
    }

    settings.remove("POLLUXKART_SENTRY_ADDRESS");
    assertRefusedNaming("POLLUXKART_SENTRY_ADDRESS must look like", output);
  }

  @ParameterizedTest
  @CsvSource({
    "POLLUXKART_SENTRY_ADDRESS,     https://hunter2@o1.ingest.de.sentry.io/2",
    "POLLUXKART_SENTRY_ADDRESS,     https://0123456789abcdef0123456789abcdef@o1.ingest.us.sentry.io/2",
    "POLLUXKART_SENTRY_ADDRESS,     https://0123456789abcdef0123456789abcdef@o1.ingest.sentry.io/2",
    "POLLUXKART_SENTRY_ADDRESS,     http://0123456789abcdef0123456789abcdef@o1.ingest.de.sentry.io/2",
    "POLLUXKART_SENTRY_ADDRESS,     https://0123456789abcdef0123456789abcdef@sentry.example/2",
    "POLLUXKART_SENTRY_ADDRESS,     http://0123456789abcdef0123456789abcdef@localhost:9000/2",
    "POLLUXKART_SENTRY_ENVIRONMENT, prod",
    "POLLUXKART_SENTRY_ENVIRONMENT, ''",
    "POLLUXKART_SENTRY_COMMIT,      latest",
    "POLLUXKART_SENTRY_COMMIT,      ''"
  })
  void doesNotReportErrorsWithAWrongValue(String name, String value, CapturedOutput output) {
    reportErrors("production", SENTRY);
    settings.put(name, value);

    assertThatThrownBy(() -> start(OnlySentry.class)).isInstanceOf(Exception.class);
    assertThat(output).contains(name).doesNotContain("hunter2", "0123456789abcdef");
  }

  /** So a developer can look at a report, and nothing leaves the machine. */
  @Test
  void aStandInForSentryIsForADevelopersOwnMachine() {
    reportErrors("local", "http://0123456789abcdef0123456789abcdef@localhost:9000/2");

    try (var context = start(OnlySentry.class)) {
      var sentry = context.getBean(SentrySettings.class);
      assertThat(sentry.inbox()).hasToString("http://localhost:9000/api/2/envelope/");
      assertThat(sentry.key()).isEqualTo("0123456789abcdef0123456789abcdef");
      assertThat(sentry.toString()).contains("local").doesNotContain("0123456789abcdef");
    }
  }

  private void reportErrors(String environment, String address) {
    settings.put("POLLUXKART_SENTRY_SEND", "true");
    settings.put("POLLUXKART_SENTRY_ADDRESS", address);
    settings.put("POLLUXKART_SENTRY_ENVIRONMENT", environment);
    settings.put("POLLUXKART_SENTRY_COMMIT", "0123456789012345678901234567890123456789");
  }

  @Test
  void neverPrintsASecret(CapturedOutput output) {
    start().close();
    settings.put("POLLUXKART_DATABASE_APP_PASSWORD", "hunter2");
    assertThatThrownBy(this::start).isInstanceOf(Exception.class);

    assertThat(output).contains("pk_app").doesNotContain("hunter2", TestDatabase.APP_PASSWORD);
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
                .collect(Collectors.toSet());

    assertThat(example().keySet()).containsExactlyInAnyOrderElementsOf(inTheProgram);
  }

  @Test
  void runsInUtcWhateverTheMachineIsSetTo() {
    TimeZone before = TimeZone.getDefault();
    try {
      TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
      PolluxKartApplication.main(
          new String[] {
            "--spring.main.web-application-type=none",
            "--polluxkart.database.url=" + TestDatabase.shared()
          });

      assertThat(TimeZone.getDefault().getID()).isEqualTo("UTC");
    } finally {
      TimeZone.setDefault(before);
    }
  }

  private void assertRefusedNaming(String name, CapturedOutput output) {
    assertThatThrownBy(this::start).isInstanceOf(Exception.class);
    assertThat(output).contains(name);
  }

  private static Stream<String> names() {
    return Stream.of(
        "POLLUXKART_SITE_PUBLIC_URL",
        "POLLUXKART_DATABASE_URL",
        "POLLUXKART_DATABASE_APP_PASSWORD",
        "POLLUXKART_LIMITS_REQUESTS_PER_MINUTE",
        "POLLUXKART_GOOGLE_CLIENT_ID",
        "POLLUXKART_GOOGLE_CLIENT_SECRET",
        "POLLUXKART_NOTIFICATION_TRANSPORT",
        "POLLUXKART_NOTIFICATION_SENDER",
        "POLLUXKART_NOTIFICATION_CONTENT_KEY",
        "POLLUXKART_MEDIA_STORE",
        "POLLUXKART_MEDIA_ADDRESS",
        "POLLUXKART_INVOICE_STORE",
        "POLLUXKART_RAZORPAY_MODE",
        "POLLUXKART_RAZORPAY_KEY_ID",
        "POLLUXKART_RAZORPAY_KEY_SECRET",
        "POLLUXKART_RAZORPAY_WEBHOOK_SECRET",
        "POLLUXKART_SENTRY_SEND");
  }

  private ConfigurableApplicationContext start() {
    return start(PolluxKartApplication.class);
  }

  private ConfigurableApplicationContext start(Class<?> program) {
    var environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .replace(
            StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            new SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, settings));
    return new SpringApplicationBuilder(program)
        .environment(environment)
        .web(WebApplicationType.NONE)
        // Only the program's own file, without the values the other tests use.
        .run("--spring.config.location=classpath:/application.yml");
  }

  @EnableConfigurationProperties({
    SiteSettings.class,
    LimitSettings.class,
    DatabaseSettings.class,
    MigratorSettings.class,
    NotificationSettings.class,
    GoogleSettings.class,
    IdentitySettings.class,
    MediaSettings.class,
    InvoiceSettings.class,
    WebsiteSettings.class,
    RazorpaySettings.class,
    SentrySettings.class
  })
  static class EverySetting {}

  /** Never the whole shop with an address of Sentry: an error in it would go there. */
  @EnableConfigurationProperties(SentrySettings.class)
  static class OnlySentry {}

  private static Map<String, String> example() throws IOException {
    var lines = new Properties();
    lines.load(new StringReader(Files.readString(EXAMPLE)));
    var values = new HashMap<String, String>();
    lines.forEach((name, value) -> values.put((String) name, (String) value));
    return values;
  }
}
