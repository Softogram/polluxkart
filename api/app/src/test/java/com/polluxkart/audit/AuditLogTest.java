package com.polluxkart.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.MovableClock;
import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The log over a real database, with the rights that the running shop has. */
@IntegrationTest
class AuditLogTest {

  private static final MovableClock CLOCK = new MovableClock();

  @Autowired private ApplicationEventPublisher events;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private JdbcTemplate database;

  /** Nothing can be deleted here, so every test asks for its own. */
  private final String subject = UUID.randomUUID().toString();

  @Test
  void anEntryIsWrittenWithEverythingThatItSays() {
    var admin = new UserId(UUID.randomUUID());
    MDC.put("requestId", "request-of-the-admin");
    try {
      publish(entry(Actor.admin(admin), new Change(AuditedField.USER_ROLE, null, "ADMIN")));
    } finally {
      MDC.remove("requestId");
    }

    Map<String, Object> row = onlyRow();
    assertThat(row)
        .containsEntry("actor", "ADMIN")
        .containsEntry("actor_id", admin.value())
        .containsEntry("action", "USER_PASSWORD_CHANGED")
        .containsEntry("request_id", "request-of-the-admin");
    assertThat(row.get("happened_at")).hasToString(Timestamp.from(CLOCK.instant()).toString());
    assertThat(row.get("changes"))
        .hasToString("[{\"after\": \"ADMIN\", \"field\": \"USER_ROLE\", \"before\": null}]");
  }

  @Test
  void aChangeThatIsUndoneLeavesNoEntry() {
    var undone = entry(Actor.stranger());
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              events.publishEvent(undone);
              status.setRollbackOnly();
            });
    String other = UUID.randomUUID().toString();
    publish(
        AuditEntry.now(CLOCK, Actor.stranger(), AuditedAction.USER_SIGN_IN_BLOCKED, other));

    await().atMost(Duration.ofSeconds(10)).until(() -> rows(other).size() == 1);
    assertThat(rows(subject)).isEmpty();
  }

  /** A server that stops at the wrong moment delivers an event a second time. */
  @Test
  void theSameEntryTwiceIsWrittenOnce() {
    var entry = entry(Actor.stranger());

    publish(entry);
    publish(entry);

    await()
        .atMost(Duration.ofSeconds(10))
        .until(
            () ->
                database.queryForObject(
                        """
                        SELECT count(*) FROM platform.event_publication
                         WHERE serialized_event LIKE '%' || ? || '%' AND status = 'COMPLETED'
                        """,
                        Integer.class,
                        subject)
                    == 2);
    assertThat(rows(subject)).hasSize(1);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "UPDATE audit.audit_log SET actor = 'SHOP'",
        "DELETE FROM audit.audit_log",
        "TRUNCATE audit.audit_log",
        "ALTER TABLE audit.audit_log DISABLE TRIGGER ALL"
      })
  void theShopCannotRewriteHistory(String sql) {
    assertThatThrownBy(() -> database.execute(sql))
        .isInstanceOf(DataAccessException.class)
        .hasMessageMatching("(?s).*(permission denied|must be owner).*");
  }

  @Test
  void anActorWithAnAccountHasANameAndNobodyElseHas() {
    assertThatThrownBy(() -> new Actor(Actor.Kind.ADMIN, null)).hasMessage("ADMIN needs a user");
    assertThatThrownBy(() -> new Actor(Actor.Kind.SHOP, new UserId(UUID.randomUUID())))
        .hasMessage("SHOP has no user");
  }

  private AuditEntry entry(Actor actor, Change... changes) {
    return AuditEntry.now(CLOCK, actor, AuditedAction.USER_PASSWORD_CHANGED, subject, changes);
  }

  private void publish(AuditEntry entry) {
    new TransactionTemplate(transactions).executeWithoutResult(s -> events.publishEvent(entry));
  }

  private Map<String, Object> onlyRow() {
    await().atMost(Duration.ofSeconds(10)).until(() -> !rows(subject).isEmpty());
    assertThat(rows(subject)).hasSize(1);
    return rows(subject).getFirst();
  }

  private List<Map<String, Object>> rows(String of) {
    return database.queryForList("SELECT * FROM audit.audit_log WHERE subject = ?", of);
  }
}
