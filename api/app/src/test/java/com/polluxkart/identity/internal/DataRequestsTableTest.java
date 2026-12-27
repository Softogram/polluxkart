package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.TableOwner;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * The record of each copy of a shopper's data (#166) is the shop's proof that it answered, so the database
 * keeps it as it was, whatever our code does.
 */
class DataRequestsTableTest extends IdentityIntegrationTest {

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      quoteCharacter = '"',
      textBlock =
          """
          data_requests_kind_known           ; 'CORRECT' ; 'DONE'    ; now() - interval '1 second'
          data_requests_status_known         ; 'EXPORT'  ; 'LOST'    ; now() - interval '1 second'
          data_requests_answered_after_asked ; 'EXPORT'  ; 'DONE'    ; now() + interval '1 second'
          data_requests_answered_once_over   ; 'EXPORT'  ; 'STARTED' ; now() - interval '1 second'
          """)
  void theDatabaseRefusesARecordThatIsNotTrue(
      String rule, String kind, String status, String asked) {
    UUID priya = addAccount(PRIYA);

    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO identity.data_requests (user_id, kind, status, asked_at, answered_at)"
                        + " VALUES (?, "
                        + String.join(", ", kind, status, asked)
                        + ", now())",
                    priya))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("\"" + rule + "\"");
  }

  @Test
  void aFinishedRequestHasAnAnswerAndAnOpenOneHasNone() {
    UUID priya = addAccount(PRIYA);

    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO identity.data_requests (user_id, kind, status, asked_at)"
                        + " VALUES (?, 'EXPORT', 'DONE', now())",
                    priya))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("\"data_requests_answered_once_over\"");
  }

  /** The shop may write the answer once, and nothing else. */
  @ParameterizedTest
  @ValueSource(
      strings = {"asked_at = now()", "kind = 'EXPORT'", "user_id = user_id", "id = gen_random_uuid()"})
  void theShopMayNotChangeWhatWasAsked(String change) {
    UUID priya = addAccount(PRIYA);
    started(priya);

    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE identity.data_requests SET " + change + " WHERE user_id = ?", priya))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  @Test
  void anAnsweredRequestStaysAsItWasAnswered() {
    UUID priya = addAccount(PRIYA);
    started(priya);
    database.update(
        "UPDATE identity.data_requests SET status = 'DONE', answered_at = asked_at WHERE user_id = ?", priya);

    for (String change : List.of("status = 'FAILED'", "answered_at = answered_at + interval '1 hour'")) {
      assertThatThrownBy(
              () ->
                  database.update(
                      "UPDATE identity.data_requests SET " + change + " WHERE user_id = ?", priya))
          .as(change)
          .isInstanceOf(DataIntegrityViolationException.class)
          .hasMessageContaining("a data request changes only once, when it is answered");
    }
    assertThat(statusOf(priya)).isEqualTo("DONE");
  }

  @Test
  void anOpenRequestCannotBeAnsweredWithStarted() {
    UUID priya = addAccount(PRIYA);
    started(priya);

    assertThatThrownBy(
            () ->
                database.update(
                    "UPDATE identity.data_requests SET status = 'STARTED' WHERE user_id = ?", priya))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("a data request changes only once, when it is answered");
  }

  /** The trigger stands behind the rights, for a login that has more of them. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "asked_at = asked_at - interval '1 hour'",
        "kind = 'CORRECT'",
        "user_id = gen_random_uuid()",
        "id = gen_random_uuid()"
      })
  void evenItsOwnerCannotChangeWhatWasAsked(String column) {
    UUID priya = addAccount(PRIYA);
    started(priya);
    String answer = "status = 'DONE', answered_at = now() + interval '2 hours'";

    assertThat(
            TableOwner.tries(
                "UPDATE identity.data_requests SET "
                    + column
                    + ", "
                    + answer
                    + " WHERE user_id = '"
                    + priya
                    + "'"))
        .contains("a data request changes only once, when it is answered");
    assertThat(
            TableOwner.tries(
                "UPDATE identity.data_requests SET " + answer + " WHERE user_id = '" + priya + "'"))
        .as("the one change that is allowed")
        .isEmpty();
    assertThat(statusOf(priya)).isEqualTo("STARTED");
  }

  @Test
  void theShopMayReadAddAndAnswerRequestsButNeverDeleteOne() {
    UUID priya = addAccount(PRIYA);
    started(priya);
    String rights =
        """
        SELECT string_agg(right_name, ' ' ORDER BY right_name)
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege('identity.data_requests', right_name)
        """;
    String columns =
        """
        SELECT string_agg(column_name, ' ' ORDER BY column_name)
          FROM information_schema.columns
         WHERE table_schema = 'identity' AND table_name = 'data_requests'
           AND has_column_privilege('identity.data_requests', column_name, 'UPDATE')
        """;

    assertThat(database.queryForObject(rights, String.class)).isEqualTo("INSERT SELECT");
    assertThat(database.queryForObject(columns, String.class)).isEqualTo("answered_at status");
    assertThatThrownBy(
            () -> database.update("DELETE FROM identity.data_requests WHERE user_id = ?", priya))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThat(statusOf(priya)).isEqualTo("STARTED");
  }

  @Test
  void anAccountThatIsDeletedTakesOnlyItsOwnRequests() {
    UUID priya = addAccount(PRIYA);
    UUID rahul = addAccount("rahul.verma@example.com");
    started(priya);
    started(rahul);

    database.update("DELETE FROM identity.users WHERE id = ?", priya);

    assertThat(statusOf(rahul)).isEqualTo("STARTED");
    assertThat(
            database.queryForObject(
                "SELECT count(*) FROM identity.data_requests WHERE user_id = ?", Integer.class, priya))
        .isZero();
  }

  // Helpers.

  private void started(UUID account) {
    database.update(
        "INSERT INTO identity.data_requests (user_id, kind, status, asked_at) VALUES (?, 'EXPORT', 'STARTED', now())",
        account);
  }

  private String statusOf(UUID account) {
    return database.queryForObject(
        "SELECT status FROM identity.data_requests WHERE user_id = ?", String.class, account);
  }
}
