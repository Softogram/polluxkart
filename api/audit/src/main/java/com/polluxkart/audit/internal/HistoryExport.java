package com.polluxkart.audit.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditHistoryApi;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.PersonalEntry;
import com.polluxkart.audit.api.PersonalEntry.About;
import com.polluxkart.audit.api.PersonalEntry.By;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Audit's part of a shopper's copy of their data. An entry names other people only by their ids, so this is the
 * one place that knows which ids are of somebody else, and it gives none of them away.
 */
@Service
class HistoryExport implements AuditHistoryApi {

  /** An action about an account begins with this, and its subject is that account's id (#104). */
  private static final String ABOUT_AN_ACCOUNT = "USER_";

  private final JdbcClient database;
  private final JsonMapper json;

  HistoryExport(JdbcClient database, JsonMapper json) {
    this.database = database;
    this.json = json;
  }

  @Override
  public List<PersonalEntry> historyOf(UserId user) {
    return database
        .sql(
            """
            SELECT happened_at, actor, actor_id, action, subject, changes FROM audit.audit_log
             WHERE subject = :subject OR actor_id = :user
             ORDER BY happened_at DESC, id DESC
            """)
        .param("subject", user.value().toString())
        .param("user", user.value())
        .query((row, number) -> entry(row, user))
        .list();
  }

  private PersonalEntry entry(ResultSet row, UserId user) throws SQLException {
    AuditedAction action = AuditedAction.valueOf(row.getString("action"));
    String subject = row.getString("subject");
    About about = aboutOf(action, subject, user);
    return new PersonalEntry(
        row.getTimestamp("happened_at").toInstant(),
        action,
        byOf(Actor.Kind.valueOf(row.getString("actor")), row.getObject("actor_id", UUID.class), user),
        about,
        about == About.OTHER ? subject : null,
        List.of(json.readValue(row.getString("changes"), Change[].class)));
  }

  private static By byOf(Actor.Kind kind, @Nullable UUID actor, UserId user) {
    if (user.value().equals(actor)) {
      return By.THEM;
    }
    return switch (kind) {
      case ADMIN -> By.AN_ADMIN;
      case CUSTOMER -> By.ANOTHER_SHOPPER;
      case STRANGER -> By.STRANGER;
      case SHOP -> By.SHOP;
      case OPERATOR -> By.OPERATOR;
    };
  }

  private static About aboutOf(AuditedAction action, @Nullable String subject, UserId user) {
    if (subject == null) {
      return About.NOTHING;
    }
    if (!action.name().startsWith(ABOUT_AN_ACCOUNT)) {
      return About.OTHER;
    }
    return subject.equals(user.value().toString()) ? About.THEIR_ACCOUNT : About.ANOTHER_ACCOUNT;
  }
}
