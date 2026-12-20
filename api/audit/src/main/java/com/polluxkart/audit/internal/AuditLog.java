package com.polluxkart.audit.internal;

import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Writes the entries down. The database lets nobody change or delete one, not even this program. */
@Component
class AuditLog {

  private final JdbcClient database;
  private final JsonMapper json;

  AuditLog(JdbcClient database, JsonMapper json) {
    this.database = database;
    this.json = json;
  }

  @ApplicationModuleListener(id = "audit.write")
  void on(AuditEntry entry) {
    database
        .sql(
            """
            INSERT INTO audit.audit_log
                (id, happened_at, actor, actor_id, action, subject, changes, request_id)
            VALUES (:id, :happenedAt, :actor, :actorId, :action, :subject, :changes::jsonb, :requestId)
            ON CONFLICT (id) DO NOTHING
            """)
        .param("id", entry.id())
        .param("happenedAt", Timestamp.from(entry.happenedAt()))
        .param("actor", entry.actor().kind().name())
        .param("actorId", Optional.ofNullable(entry.actor().user()).map(UserId::value).orElse(null))
        .param("action", entry.action().name())
        .param("subject", entry.subject())
        .param("changes", json.writeValueAsString(entry.changes()))
        .param("requestId", entry.requestId())
        .update();
  }
}
