package com.polluxkart;

import com.polluxkart.identity.internal.Sessions;
import com.polluxkart.shared.UserId;
import java.util.UUID;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.jdbc.core.JdbcTemplate;

/** People who are signed in already, for tests that are not about signing in. */
@TestComponent
public class People {

  /** @param id of the account */
  public record Person(UUID id, Browser browser) {}

  private final JdbcTemplate database;
  private final Sessions sessions;

  People(JdbcTemplate database, Sessions sessions) {
    this.database = database;
    this.sessions = sessions;
  }

  public Person shopper(int port) {
    return signedIn(port, "CUSTOMER");
  }

  /** Who has entered a code too. */
  public Person admin(int port) {
    return signedIn(port, "ADMIN");
  }

  private Person signedIn(int port, String role) {
    UUID id =
        database.queryForObject(
            """
            INSERT INTO identity.users (email, role, created_at)
            VALUES (?, ?, now()) RETURNING id
            """,
            UUID.class,
            UUID.randomUUID() + "@example.com",
            role);
    var session = sessions.start(new UserId(id), null, role.equals("ADMIN"));
    return new Person(id, new Browser(port).with(session.value()));
  }
}
