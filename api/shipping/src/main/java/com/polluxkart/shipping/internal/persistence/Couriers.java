package com.polluxkart.shipping.internal.persistence;

import com.polluxkart.shipping.internal.Courier;
import com.polluxkart.shipping.internal.CourierStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The shop may read, add and change couriers, and the database refuses it a delete. */
@Repository
public class Couriers {

  private final JdbcClient database;

  Couriers(JdbcClient database) {
    this.database = database;
  }

  public List<Courier> all() {
    return database
        .sql(
            """
            SELECT id, version, name, tracking_page, status FROM shipping.couriers
             ORDER BY status = 'HIDDEN', lower(name), id
            """)
        .query(Courier.class)
        .list();
  }

  public Optional<Courier> find(UUID id) {
    return database
        .sql("SELECT id, version, name, tracking_page, status FROM shipping.couriers WHERE id = :id")
        .param("id", id)
        .query(Courier.class)
        .optional();
  }

  /** The row stays as it is until the end of the transaction, so a decision about it stays true. */
  public Optional<Courier> findAndHold(UUID id) {
    return database
        .sql(
            """
            SELECT id, version, name, tracking_page, status FROM shipping.couriers
             WHERE id = :id FOR UPDATE
            """)
        .param("id", id)
        .query(Courier.class)
        .optional();
  }

  /** Returns nothing when another courier has this name in any letters. */
  public Optional<UUID> add(String name, @Nullable String trackingPage) {
    return database
        .sql(
            """
            INSERT INTO shipping.couriers (name, tracking_page) VALUES (:name, :page)
            ON CONFLICT DO NOTHING
            RETURNING id
            """)
        .param("name", name)
        .param("page", trackingPage)
        .query(UUID.class)
        .optional();
  }

  /**
   * Returns false when another courier has this name. PostgreSQL accepts nothing more in this transaction
   * then.
   */
  public boolean change(UUID id, String name, @Nullable String trackingPage) {
    try {
      database
          .sql(
              """
              UPDATE shipping.couriers SET name = :name, tracking_page = :page, version = version + 1
               WHERE id = :id
              """)
          .param("name", name)
          .param("page", trackingPage)
          .param("id", id)
          .update();
      return true;
    } catch (DuplicateKeyException taken) {
      return false;
    }
  }

  /** The version stays: see {@code CourierAdmin.changeStatus}. */
  public void changeStatus(UUID id, CourierStatus status) {
    database
        .sql("UPDATE shipping.couriers SET status = :status WHERE id = :id")
        .param("status", status.name())
        .param("id", id)
        .update();
  }
}
