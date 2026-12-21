package com.polluxkart.shipping;

import static com.polluxkart.Browser.atOnce;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * How an admin keeps the couriers, and the link that a shopper would get. The tests share one database and
 * the shop may not delete a courier, so each test gives its couriers names of their own.
 */
@IntegrationTest
class CouriersTest {

  private static final String COURIERS = "/api/v1/admin/shipping/couriers";
  private static final String PAGE = "https://courier.example/track/{number}";
  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Person admin;
  private Browser browser;
  /** In front of every name of one test, so that it finds its own couriers among the others. */
  private String own;

  @BeforeEach
  void anAdmin() {
    admin = people.admin(port);
    browser = admin.browser();
    own = UUID.randomUUID().toString().substring(0, 8) + " ";
  }

  @Test
  void aCourierIsAddedWithOrWithoutATrackingPage() {
    String swift = add(own + "Swift", PAGE);
    String town = add(own + "Town Post", null);

    assertThat(browser.get(COURIERS + "/" + swift).body())
        .isEqualTo(
            """
            {"id":"%s","version":0,"name":"%sSwift","trackingPage":"%s","status":"OFFERED"}"""
                .formatted(swift, own, PAGE));
    assertThat(read(town).path("trackingPage").isNull()).isTrue();
    assertThat(ownIds()).contains(swift, town);
  }

  /** Each of these is a page that the rules take, so the database must take it too. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        PAGE,
        "https://courier.example/track?awb={number}",
        "https://courier.example/#/{number}",
        "https://courier.example/?a=1&awb={number}&b=2",
        "https://www.courier.example:8443/t/{number}/details",
        "https://courier.example/t?q={number}&from=@shop",
        "https://courier.example?{number}",
        "https://courier.example#{number}"
      })
  void theDatabaseTakesEveryPageThatTheRulesTake(String page) {
    assertThat(read(add(own + "Any", "  " + page + " ")).path("trackingPage").asString())
        .isEqualTo(page);
  }

  @Test
  void theOfferedOnesComeFirstEachPartByName() {
    String gamma = add(own + "gamma", null);
    String beta = add(own + "Beta", null);
    String delta = add(own + "Delta", null);
    String alpha = add(own + "alpha", null);
    // By name alone, a hidden one would stand first.
    hide(alpha);
    hide(delta);

    assertThat(ownIds()).containsExactly(beta, gamma, alpha, delta);
  }

  @Test
  void aCourierChangesItsNameAndItsTrackingPage() {
    String id = add(own + "Swift", PAGE);
    String other = add(own + "Other", PAGE);

    assertThat(change(id, own + "Swift Express", "https://courier.example/t?awb={number}").status())
        .isEqualTo(204);

    JsonNode after = read(id);
    assertThat(after.path("name").asString()).isEqualTo(own + "Swift Express");
    assertThat(after.path("trackingPage").asString())
        .isEqualTo("https://courier.example/t?awb={number}");
    assertThat(after.path("version").asLong()).isEqualTo(1);
    assertThat(read(other).path("name").asString()).isEqualTo(own + "Other");
    assertThat(read(other).path("version").asLong()).isZero();

    assertThat(change(id, own + "Swift Express", null).status()).isEqualTo(204);
    assertThat(read(id).path("trackingPage").isNull()).as("taken away").isTrue();
    assertThat(read(id).path("version").asLong()).isEqualTo(2);
    assertThat(read(other).path("trackingPage").asString()).isEqualTo(PAGE);

    assertThat(change(id, own + "Swift Express", PAGE).status()).isEqualTo(204);
    assertThat(read(id).path("trackingPage").asString()).as("given again").isEqualTo(PAGE);
    assertThat(read(id).path("version").asLong()).isEqualTo(3);
  }

  @Test
  void theSameCourierInOtherLettersIsRefused() {
    String swift = add(own + "Swift", PAGE);
    String town = add(own + "Town Post", null);

    assertExists(browser.post(COURIERS, form(own.toUpperCase() + "SWIFT", null)));
    assertExists(change(town, own + "swift", PAGE));
    assertThat(read(town).path("name").asString()).isEqualTo(own + "Town Post");
    assertThat(read(town).path("trackingPage").isNull()).isTrue();

    assertThat(change(swift, own + "SWIFT", PAGE).status()).as("its own name").isEqualTo(204);
    assertThat(read(swift).path("name").asString()).isEqualTo(own + "SWIFT");
  }

  /** Or the second admin would bring back the old values, without seeing that they had changed. */
  @Test
  void nobodyUndoesWhatTheyHaveNotSeen() {
    String id = add(own + "Swift", PAGE);
    String old = newest(id);
    change(id, own + "Swift Express", PAGE);

    Answer late = browser.put(old, form(own + "Swift", null));

    assertThat(late.status()).isEqualTo(409);
    assertThat(late.code()).isEqualTo("concurrent_update");
    assertThat(read(id).path("name").asString()).isEqualTo(own + "Swift Express");
    assertThat(read(id).path("trackingPage").asString()).isEqualTo(PAGE);
  }

  @Test
  void twoAdminsWithTheSameIdeaMakeOneCourier() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      var swift = form(own + "Swift " + round, PAGE);

      List<Answer> answers =
          atOnce(() -> browser.post(COURIERS, swift), () -> other.post(COURIERS, swift));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
      assertThat(answers).extracting(Answer::code).containsExactlyInAnyOrder(null, "courier_exists");
    }
  }

  @Test
  void twoAdminsCannotChangeACourierAtTheSameMoment() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      String swift = newest(add(own + "Swift " + round, PAGE));
      var one = form(own + "One " + round, PAGE);
      var two = form(own + "Two " + round, null);

      List<Answer> answers = atOnce(() -> browser.put(swift, one), () -> other.put(swift, two));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
      assertThat(answers)
          .extracting(Answer::code)
          .containsExactlyInAnyOrder(null, "concurrent_update");
    }
  }

  @Test
  void twoCouriersCannotGetOneNameAtTheSameMoment() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 10; round++) {
      String one = newest(add(own + "One " + round, null));
      String two = newest(add(own + "Two " + round, null));
      var swift = form(own + "Swift " + round, null);

      List<Answer> answers = atOnce(() -> browser.put(one, swift), () -> other.put(two, swift));

      assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
      assertThat(answers).extracting(Answer::code).containsExactlyInAnyOrder(null, "courier_exists");
    }
  }

  @Test
  void aCourierNeedsAShortNameAndAShortTrackingPage() {
    String id = add(own + "Swift", PAGE);
    String longest = "https://courier.example/{number}" + "a".repeat(468);
    assertThat(longest).hasSize(500);
    record Wrong(String name, String page, String field) {}

    for (Wrong wrong :
        List.of(
            new Wrong(" ", PAGE, "name"),
            new Wrong("a".repeat(61), PAGE, "name"),
            new Wrong(own + "Long", longest + "a", "trackingPage"))) {
      for (Answer answer :
          List.of(
              browser.post(COURIERS, form(wrong.name(), wrong.page())),
              change(id, wrong.name(), wrong.page()))) {
        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.code()).isEqualTo("validation_failed");
        JsonNode error = JSON.readTree(answer.body()).path("errors").path(0);
        assertThat(error.path("field").asString()).isEqualTo(wrong.field());
      }
    }
    assertThat(read(id).path("name").asString()).isEqualTo(own + "Swift");
    add(own + "a".repeat(51), longest);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          http://courier.example/{number}        | tracking_page_not_https
          courier.example/track/{number}         | tracking_page_not_https
          HTTPS://courier.example/{number}       | tracking_page_not_https
          https://courier.example/track/12345    | tracking_page_without_number
          https://courier.example/{number}/{number} | tracking_page_without_number
          https://courier.example/{awb}          | tracking_page_without_number
          https://courier .example/{number}      | tracking_page_invalid
          https://user@courier.example/{number}  | tracking_page_invalid
          https://cöurier.example/{number}       | tracking_page_invalid
          https://{number}.courier.example/      | tracking_page_number_too_early
          https://courier.example{number}        | tracking_page_number_too_early
          """)
  void aWrongTrackingPageIsRefusedWithWhatIsWrong(String page, String code) {
    String id = add(own + "Swift", PAGE);

    for (Answer answer :
        List.of(browser.post(COURIERS, form(own + "New", page)), change(id, own + "Swift", page))) {
      assertThat(answer.status()).isEqualTo(400);
      assertThat(answer.code()).isEqualTo(code);
    }
    assertThat(read(id).path("trackingPage").asString()).isEqualTo(PAGE);
    assertThat(read(id).path("version").asLong()).isZero();
    assertThat(ownIds()).containsExactly(id);
  }

  @Test
  void aHiddenCourierCanBeOfferedAgainAndKeepsItsVersion() {
    String id = add(own + "Swift", PAGE);
    change(id, own + "Swift", "https://courier.example/t/{number}");

    assertThat(status(id, "HIDDEN").status()).isEqualTo(204);
    assertThat(read(id).path("status").asString()).isEqualTo("HIDDEN");
    assertThat(read(id).path("version").asLong()).isEqualTo(1);
    assertThat(status(id, "HIDDEN").status()).as("a second time").isEqualTo(204);

    assertThat(status(id, "OFFERED").status()).isEqualTo(204);
    assertThat(read(id).path("status").asString()).isEqualTo("OFFERED");
    assertThat(read(id).path("version").asLong()).isEqualTo(1);
  }

  @Test
  void aStatusThatIsNoneIsRefused() {
    String id = add(own + "Swift", PAGE);

    Answer answer = browser.put(COURIERS + "/" + id + "/status", Map.of("status", "GONE"));

    assertThat(answer.status()).isEqualTo(400);
    assertThat(read(id).path("status").asString()).isEqualTo("OFFERED");
  }

  /** The form does not hold the status, so saving it never shows a courier again. */
  @Test
  void aHiddenCourierStaysHiddenWhenItsFormIsSaved() {
    String id = add(own + "Swift", PAGE);
    String form = newest(id);
    hide(id);

    assertThat(browser.put(form, form(own + "Swift Express", PAGE)).status()).isEqualTo(204);

    assertThat(read(id).path("status").asString()).isEqualTo("HIDDEN");
    assertThat(read(id).path("name").asString()).isEqualTo(own + "Swift Express");
  }

  @Test
  void anAdminSeesTheLinkThatAShopperWouldGet() {
    String id = add(own + "Swift", "https://courier.example/t?awb={number}&lang=en");

    Answer answer = tracking(id, "  AB/12?x#y&z %  ");

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.body())
        .isEqualTo(
            """
            {"courier":"%sSwift","trackingNumber":"AB/12?x#y&z %%",\
            "link":"https://courier.example/t?awb=AB%%2F12%%3Fx%%23y%%26z%%20%%25&lang=en"}"""
                .formatted(own));
  }

  /** The links of parcels that a hidden courier carried keep working. */
  @Test
  void aHiddenCourierStillGivesItsLinks() {
    String id = add(own + "Swift", PAGE);
    hide(id);

    assertThat(JSON.readTree(tracking(id, "42").body()).path("link").asString())
        .isEqualTo("https://courier.example/track/42");
  }

  @Test
  void aCourierWithoutATrackingPageGivesTheNameAndTheNumber() {
    String id = add(own + "Town Post", null);

    assertThat(tracking(id, "EE123456789IN").body())
        .isEqualTo(
            "{\"courier\":\"%sTown Post\",\"trackingNumber\":\"EE123456789IN\",\"link\":null}"
                .formatted(own));
  }

  @Test
  void aTrackingNumberHasOneToFortySigns() {
    String id = add(own + "Swift", PAGE);

    for (String number : List.of("", "   ", "1".repeat(41))) {
      Answer answer = tracking(id, number);
      assertThat(answer.status()).isEqualTo(400);
      assertThat(answer.code()).isEqualTo("tracking_number_invalid");
    }
    assertThat(tracking(id, "1".repeat(40)).status()).isEqualTo(200);
  }

  @Test
  void aCourierThatDoesNotExistIsNotFound() {
    String nobody = COURIERS + "/" + UUID.randomUUID();

    for (Answer answer :
        List.of(
            browser.get(nobody),
            browser.put(nobody + "?version=0", form(own + "Swift", PAGE)),
            browser.put(nobody + "/status", Map.of("status", "HIDDEN")),
            browser.get(nobody + "/tracking?number=42"))) {
      assertThat(answer.status()).isEqualTo(404);
      assertThat(answer.code()).isEqualTo("courier_not_found");
    }
  }

  /** It is hidden instead, so that the links of parcels that it carried keep working. */
  @Test
  void aCourierCannotBeDeleted() {
    String id = add(own + "Swift", PAGE);

    Answer answer = browser.delete(COURIERS + "/" + id);

    assertThat(answer.status()).isEqualTo(405);
    assertThat(read(id).path("name").asString()).isEqualTo(own + "Swift");
  }

  @Test
  void everyChangeIsInTheHistoryAndNothingElse() {
    String id = add(own + "Swift", PAGE);
    change(id, own + "Swift", "https://courier.example/t/{number}");
    // Nothing is different afterwards, so nothing is written down, and the version stays.
    assertThat(change(id, own + "Swift", "https://courier.example/t/{number}").status())
        .isEqualTo(204);
    assertThat(read(id).path("version").asLong()).isEqualTo(1);
    change(id, own + "Swift Express", null);
    hide(id);
    hide(id);
    assertThat(status(id, "OFFERED").status()).isEqualTo(204);
    tracking(id, "42");
    String town = add(own + "Town", null);

    assertThat(AuditLog.of(database, admin, id, 5))
        .containsExactly(
            "COURIER_ADDED COURIER_NAME null->%sSwift, TRACKING_PAGE null->%s".formatted(own, PAGE),
            "COURIER_CHANGED TRACKING_PAGE %s->https://courier.example/t/{number}".formatted(PAGE),
            ("COURIER_CHANGED COURIER_NAME %sSwift->%sSwift Express,"
                    + " TRACKING_PAGE https://courier.example/t/{number}->null")
                .formatted(own, own),
            "COURIER_HIDDEN COURIER_STATUS OFFERED->HIDDEN",
            "COURIER_OFFERED COURIER_STATUS HIDDEN->OFFERED");
    assertThat(AuditLog.of(database, admin, town, 1))
        .containsExactly("COURIER_ADDED COURIER_NAME null->%sTown".formatted(own));
  }

  /** Our code asks for all of this first. A mistake in it must not reach what shoppers see. */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      quoteCharacter = '"',
      textBlock =
          """
          couriers_name_length             ; ''                     ; NULL                                           ; 'OFFERED'
          couriers_name_length             ; repeat('a', 61)        ; NULL                                           ; 'OFFERED'
          couriers_name_uq                 ; upper(:taken)          ; NULL                                           ; 'OFFERED'
          couriers_tracking_page_form      ; :name                  ; 'http://courier.example/{number}'              ; 'OFFERED'
          couriers_tracking_page_form      ; :name                  ; 'https://courier.example/track'                ; 'OFFERED'
          couriers_tracking_page_form      ; :name                  ; 'https://courier.example/{number}/{number}'    ; 'OFFERED'
          couriers_tracking_page_form      ; :name                  ; 'https://courier.example/{number}?{x}'         ; 'OFFERED'
          couriers_tracking_page_form      ; :name                  ; 'https://{number}.courier.example/'            ; 'OFFERED'
          couriers_tracking_page_form      ; :name                  ; 'https://courier.example{number}'              ; 'OFFERED'
          couriers_tracking_page_form      ; :name                  ; 'https://user@courier.example/{number}'        ; 'OFFERED'
          couriers_tracking_page_printable ; :name                  ; 'https://courier.example/a b/{number}'         ; 'OFFERED'
          couriers_tracking_page_printable ; :name                  ; 'https://courier.example/é/{number}'           ; 'OFFERED'
          couriers_tracking_page_form      ; :name                  ; ''                                             ; 'OFFERED'
          couriers_tracking_page_length    ; :name                  ; 'https://courier.example/{number}' || repeat('a', 469) ; 'OFFERED'
          couriers_status_known            ; :name                  ; NULL                                           ; 'GONE'
          """)
  void theDatabaseRefusesWhatOurCodeMustNotSend(
      String rule, String name, String page, String status) {
    String taken = own + "Taken";
    add(taken, null);
    String row =
        String.join(", ", name, page, status)
            .replace(":taken", quoted(taken))
            .replace(":name", quoted(own + "Row"));

    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO shipping.couriers (name, tracking_page, status) VALUES ("
                        + row
                        + ")"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("\"" + rule + "\"");
  }

  /** A courier that a parcel names must always be there, whatever our code does. */
  @Test
  void theShopMayAddAndChangeCouriersButNeverDeleteOne() {
    String id = add(own + "Swift", PAGE);
    String rights =
        """
        SELECT string_agg(right_name, ' ' ORDER BY right_name)
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege('shipping.couriers', right_name)
        """;

    assertThat(database.queryForObject(rights, String.class)).isEqualTo("INSERT SELECT UPDATE");
    assertThatThrownBy(() -> database.update("DELETE FROM shipping.couriers WHERE id = ?::uuid", id))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThat(read(id).path("name").asString()).isEqualTo(own + "Swift");
  }

  private String add(String name, String page) {
    Answer answer = browser.post(COURIERS, form(name, page));
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("id").asString();
  }

  /** As the page does, which shows the newest version. */
  private Answer change(String id, String name, String page) {
    return browser.put(newest(id), form(name, page));
  }

  private void hide(String id) {
    assertThat(status(id, "HIDDEN").status()).isEqualTo(204);
  }

  private Answer status(String id, String status) {
    return browser.put(COURIERS + "/" + id + "/status", Map.of("status", status));
  }

  private Answer tracking(String id, String number) {
    return browser.get(
        COURIERS + "/" + id + "/tracking?number=" + URLEncoder.encode(number, StandardCharsets.UTF_8));
  }

  private String newest(String id) {
    return COURIERS + "/" + id + "?version=" + read(id).required("version").asLong();
  }

  private JsonNode read(String id) {
    Answer answer = browser.get(COURIERS + "/" + id);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** The ids of this test's couriers, in the order of the list. */
  private List<String> ownIds() {
    JsonNode list = JSON.readTree(browser.get(COURIERS).body());
    return StreamSupport.stream(list.required("items").spliterator(), false)
        .filter(courier -> courier.path("name").asString().startsWith(own))
        .map(courier -> courier.path("id").asString())
        .toList();
  }

  /** Without the page, as a form that leaves the field empty. */
  private static Map<String, String> form(String name, String page) {
    var form = new HashMap<String, String>();
    form.put("name", name);
    if (page != null) {
      form.put("trackingPage", page);
    }
    return form;
  }

  private static void assertExists(Answer answer) {
    assertThat(answer.status()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("courier_exists");
  }

  private static String quoted(String text) {
    return "'" + text.replace("'", "''") + "'";
  }
}
