package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.People.Person;
import java.time.Duration;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/** Reads what an admin did to one thing. */
public final class AuditLog {

  private AuditLog() {}

  /**
   * As text such as {@code CATEGORY_CHANGED CATEGORY_NAME before->after}, in the order in which it
   * happened. It waits until there are this many entries, because they are written shortly after the
   * change.
   */
  public static List<String> of(JdbcTemplate database, Person admin, String subject, int expected) {
    var entries =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(
                () ->
                    database.queryForList(
                        """
                        SELECT rtrim(action || ' ' || coalesce((
                                 SELECT string_agg(
                                          format('%s %s->%s', change ->> 'field',
                                                 coalesce(change ->> 'before', 'null'),
                                                 coalesce(change ->> 'after', 'null')),
                                          ', ' ORDER BY change ->> 'field')
                                   FROM jsonb_array_elements(changes) change), ''))
                          FROM audit.audit_log
                         WHERE subject = ? AND actor = 'ADMIN' AND actor_id = ?
                         ORDER BY happened_at
                        """,
                        String.class,
                        subject,
                        admin.id()),
                found -> found.size() >= expected);
    assertThat(entries).hasSize(expected);
    return entries;
  }
}
