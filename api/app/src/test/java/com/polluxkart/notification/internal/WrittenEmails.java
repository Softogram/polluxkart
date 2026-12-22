package com.polluxkart.notification.internal;

import com.polluxkart.notification.internal.transport.OutgoingEmail;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The emails that wait in the outbox, opened with the shop's own key, for tests of the services that write them. The
 * job that sends is off in tests, so an email waits with its text until a test reads it.
 */
public final class WrittenEmails {

  private final JdbcTemplate database;
  private final NotificationSettings settings;
  private final JsonMapper json = new JsonMapper();

  public WrittenEmails(ApplicationContext shop) {
    this.database = shop.getBean(JdbcTemplate.class);
    this.settings = shop.getBean(NotificationSettings.class);
  }

  /** The rows of this key: none, or one, because the outbox keeps a key once. */
  public List<Map<String, Object>> rowsOf(String key) {
    return database.queryForList("SELECT * FROM notification.email_outbox WHERE dedupe_key = ?", key);
  }

  /** The email of this key as it will be sent. */
  public OutgoingEmail of(String key) {
    var rows = rowsOf(key);
    if (rows.size() != 1) {
      throw new AssertionError("expected one email " + key + ", found " + rows.size());
    }
    byte[] content = (byte[]) rows.getFirst().get("content");
    try {
      return json.readValue(settings.contentKey().decrypt(content, key), OutgoingEmail.class);
    } catch (GeneralSecurityException e) {
      throw new AssertionError("the email " + key + " does not open with the shop's key", e);
    }
  }
}
