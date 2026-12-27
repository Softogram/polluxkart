package com.polluxkart.identity.internal.persistence;

import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Where the last email of a deleted account goes (#167), for the moments until it is written down. */
@Repository
public class Farewells {

  private final JdbcClient database;

  Farewells(JdbcClient database) {
    this.database = database;
  }

  public void add(UserId user, EmailAddress email, Instant now) {
    database
        .sql(
            """
            INSERT INTO identity.farewells (user_id, email, created_at)
            VALUES (:user, cast(:email AS citext), :now)
            """)
        .param("user", user.value())
        .param("email", email.value())
        .param("now", Timestamp.from(now))
        .update();
  }

  /** Returns nothing once it is forgotten. */
  public Optional<EmailAddress> of(UserId user) {
    return database
        .sql("SELECT email::text FROM identity.farewells WHERE user_id = :user")
        .param("user", user.value())
        .query(String.class)
        .optional()
        .map(EmailAddress::new);
  }

  public void forget(UserId user) {
    database
        .sql("DELETE FROM identity.farewells WHERE user_id = :user")
        .param("user", user.value())
        .update();
  }

  public int deleteOlderThan(Instant moment) {
    return database
        .sql("DELETE FROM identity.farewells WHERE created_at <= :moment")
        .param("moment", Timestamp.from(moment))
        .update();
  }
}
