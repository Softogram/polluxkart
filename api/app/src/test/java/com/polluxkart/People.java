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

  /** Who has entered the password, and not yet the code from the phone. */
  public Person adminWithoutCode(int port) {
    return signedIn(port, "ADMIN", false);
  }

  /** A second device of the same shopper, with a session of its own. */
  public Browser anotherDevice(Person shopper, int port) {
    var session = sessions.start(new UserId(shopper.id()), null, false);
    return new Browser(port).with(session.value());
  }

  /** The same admin, on another device, who has entered the code there. */
  public Browser withCode(Person admin, int port) {
    var session = sessions.start(new UserId(admin.id()), null, true);
    return new Browser(port).with(session.value());
  }

  private Person signedIn(int port, String role) {
    return signedIn(port, role, role.equals("ADMIN"));
  }

  private Person signedIn(int port, String role, boolean codeEntered) {
    UUID id =
        database.queryForObject(
            """
            INSERT INTO identity.users (email, role, created_at)
            VALUES (?, ?, now()) RETURNING id
            """,
            UUID.class,
            UUID.randomUUID() + "@example.com",
            role);
    var session = sessions.start(new UserId(id), null, codeEntered);
    return new Person(id, new Browser(port).with(session.value()));
  }
}
