package com.polluxkart.audit.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the log for admins, the newest first. It changes nothing, and reading writes no entry, as
 * everywhere in the admin area.
 */
@Service
public class AuditSearch {

  /** The days of the filters are days in India, where the shop and its admins are. */
  static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  /**
   * The log begins in 2026, so a day before the first counts as the first, and a day after the last as the
   * last. Without these, a day such as the year 999999999 would be too large for the database.
   */
  static final LocalDate FIRST = LocalDate.of(2000, 1, 1);

  static final LocalDate LAST = LocalDate.of(9999, 12, 30);

  private final JdbcClient database;
  private final JsonMapper json;

  AuditSearch(JdbcClient database, JsonMapper json) {
    this.database = database;
    this.json = json;
  }

  /**
   * What to look for. Every part is optional, and all that are given must hold.
   *
   * @param actor the account of the admin or shopper who did it
   * @param subject the id of what it was done to, exactly as the entry has it
   * @param from the first day, in India
   * @param to the last day, in India, which counts in full
   */
  public record Filter(
      @Nullable AuditedAction action,
      @Nullable UserId actor,
      @Nullable String subject,
      @Nullable LocalDate from,
      @Nullable LocalDate to) {}

  /**
   * @param entries the newest first
   * @param isLast no older entry matches
   */
  public record Page(List<AuditEntry> entries, boolean isLast) {}

  /**
   * One page, the newest first.
   *
   * @param after the id of the last entry of the page before, or null for the newest. Entries are never
   *     deleted, so it always leads on from where that page ended. An id that is in no entry gives an
   *     empty page
   */
  public Page find(Filter filter, @Nullable UUID after, int size) {
    List<String> conditions = new ArrayList<>();
    Map<String, Object> values = new HashMap<>();
    if (filter.action() != null) {
      conditions.add("action = :action");
      values.put("action", filter.action().name());
    }
    if (filter.actor() != null) {
      conditions.add("actor_id = :actor");
      values.put("actor", filter.actor().value());
    }
    if (filter.subject() != null) {
      conditions.add("subject = :subject");
      values.put("subject", filter.subject());
    }
    if (filter.from() != null) {
      conditions.add("happened_at >= :from");
      values.put("from", startOf(within(filter.from())));
    }
    if (filter.to() != null) {
      conditions.add("happened_at < :until");
      values.put("until", startOf(within(filter.to()).plusDays(1)));
    }
    if (after != null) {
      // Older than that entry. Two entries of the same moment follow the order of their ids.
      conditions.add(
          "(happened_at, id) < (SELECT happened_at, id FROM audit.audit_log WHERE id = :after)");
      values.put("after", after);
    }
    String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
    // One more than asked for says whether there is another page.
    List<AuditEntry> found =
        database
            .sql(
                "SELECT * FROM audit.audit_log"
                    + where
                    + " ORDER BY happened_at DESC, id DESC LIMIT :limit")
            .params(values)
            .param("limit", size + 1)
            .query(this::entry)
            .list();
    return found.size() > size
        ? new Page(new ArrayList<>(found.subList(0, size)), false)
        : new Page(found, true);
  }

  private static LocalDate within(LocalDate day) {
    return day.isBefore(FIRST) ? FIRST : day.isAfter(LAST) ? LAST : day;
  }

  private static Timestamp startOf(LocalDate day) {
    return Timestamp.from(day.atStartOfDay(INDIA).toInstant());
  }

  private AuditEntry entry(ResultSet row, int number) throws SQLException {
    UUID actorId = row.getObject("actor_id", UUID.class);
    return new AuditEntry(
        row.getObject("id", UUID.class),
        row.getTimestamp("happened_at").toInstant(),
        new Actor(
            Actor.Kind.valueOf(row.getString("actor")),
            actorId == null ? null : new UserId(actorId)),
        AuditedAction.valueOf(row.getString("action")),
        row.getString("subject"),
        List.of(json.readValue(row.getString("changes"), Change[].class)),
        row.getString("request_id"));
  }
}
