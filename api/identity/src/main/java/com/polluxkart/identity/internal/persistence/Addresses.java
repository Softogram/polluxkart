package com.polluxkart.identity.internal.persistence;

import com.polluxkart.identity.api.AccountData.KeptAddress;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.identity.internal.SavedAddress;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Repository;

/**
 * The addresses of every shopper. Each query asks for the user too, so that nobody reaches the address of
 * somebody else by its id.
 */
@Repository
public class Addresses {

  private final JdbcClient database;

  Addresses(JdbcClient database) {
    this.database = database;
  }

  /** The default one is the first. */
  public List<SavedAddress> ofUser(UserId user) {
    return database
        .sql(
            """
            SELECT * FROM identity.addresses WHERE user_id = :user
             ORDER BY chosen_at DESC NULLS LAST, created_at, id
            """)
        .param("user", user.value())
        .query(Addresses::savedAddress)
        .list();
  }

  public Optional<DeliveryAddress> find(UserId user, UUID id) {
    return database
        .sql("SELECT * FROM identity.addresses WHERE id = :id AND user_id = :user")
        .param("id", id)
        .param("user", user.value())
        .query(Addresses::savedAddress)
        .optional()
        .map(SavedAddress::address);
  }

  /** Returns nothing when the user has that many already. */
  public Optional<UUID> add(UserId user, DeliveryAddress address, int atMost, Instant now) {
    var statement =
        database
            .sql(
                """
                INSERT INTO identity.addresses
                       (user_id, name, phone, line1, line2, landmark, city, state, pincode, created_at)
                SELECT :user, :name, :phone, :line1, :line2, :landmark, :city, :state, :pincode, :now
                 WHERE (SELECT count(*) FROM identity.addresses WHERE user_id = :user) < :atMost
                RETURNING id
                """)
            .param("user", user.value())
            .param("atMost", atMost)
            .param("now", Timestamp.from(now));
    return with(address, statement).query(UUID.class).optional();
  }

  /** Returns false when this user has no such address. The same holds for the two below. */
  public boolean change(UserId user, UUID id, DeliveryAddress address) {
    var statement =
        database
            .sql(
                """
                UPDATE identity.addresses
                   SET name = :name, phone = :phone, line1 = :line1, line2 = :line2,
                       landmark = :landmark, city = :city, state = :state, pincode = :pincode
                 WHERE id = :id AND user_id = :user
                """)
            .param("id", id)
            .param("user", user.value());
    return with(address, statement).update() == 1;
  }

  public boolean choose(UserId user, UUID id, Instant now) {
    return database
            .sql(
                "UPDATE identity.addresses SET chosen_at = :now WHERE id = :id AND user_id = :user")
            .param("now", Timestamp.from(now))
            .param("id", id)
            .param("user", user.value())
            .update()
        == 1;
  }

  public boolean delete(UserId user, UUID id) {
    return database
            .sql("DELETE FROM identity.addresses WHERE id = :id AND user_id = :user")
            .param("id", id)
            .param("user", user.value())
            .update()
        == 1;
  }

  private static StatementSpec with(DeliveryAddress address, StatementSpec statement) {
    return statement
        .param("name", address.name())
        .param("phone", address.phone())
        .param("line1", address.line1())
        .param("line2", address.line2())
        .param("landmark", address.landmark())
        .param("city", address.city())
        .param("state", address.state().name())
        .param("pincode", address.pincode());
  }

  private static SavedAddress savedAddress(ResultSet row, int number) throws SQLException {
    return new SavedAddress(
        row.getObject("id", UUID.class),
        new DeliveryAddress(
            row.getString("name"),
            row.getString("phone"),
            row.getString("line1"),
            row.getString("line2"),
            row.getString("landmark"),
            row.getString("city"),
            IndianState.valueOf(row.getString("state")),
            row.getString("pincode")));
  }

  /** The default one is the first, in the same order as {@link #ofUser}, with the day each was saved. */
  public List<KeptAddress> keptOf(UserId user) {
    return database
        .sql(
            """
            SELECT * FROM identity.addresses WHERE user_id = :user
             ORDER BY chosen_at DESC NULLS LAST, created_at, id
            """)
        .param("user", user.value())
        .query(
            (row, number) ->
                new KeptAddress(
                    savedAddress(row, number).address(),
                    number == 0,
                    row.getTimestamp("created_at").toInstant()))
        .list();
  }
}
