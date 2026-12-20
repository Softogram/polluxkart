package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.Brand;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class Brands {

  private final JdbcClient database;

  Brands(JdbcClient database) {
    this.database = database;
  }

  public List<Brand> all() {
    return database
        .sql("SELECT * FROM catalog.brands ORDER BY lower(name), id")
        .query(Brand.class)
        .list();
  }

  public Optional<Brand> find(String slug) {
    return database
        .sql("SELECT * FROM catalog.brands WHERE slug = :slug")
        .param("slug", slug)
        .query(Brand.class)
        .optional();
  }

  /** The row stays as it is until the end of the transaction, so a decision about it stays true. */
  public Optional<Brand> findAndHold(UUID id) {
    return database
        .sql("SELECT * FROM catalog.brands WHERE id = :id FOR UPDATE")
        .param("id", id)
        .query(Brand.class)
        .optional();
  }

  /** Returns nothing when another brand has this slug or this name. */
  public Optional<UUID> add(String slug, String name) {
    return database
        .sql(
            """
            INSERT INTO catalog.brands (slug, name) VALUES (:slug, :name)
            ON CONFLICT DO NOTHING
            RETURNING id
            """)
        .param("slug", slug)
        .param("name", name)
        .query(UUID.class)
        .optional();
  }

  /**
   * Returns false when another brand has this name. PostgreSQL accepts nothing more in this transaction
   * then.
   */
  public boolean rename(UUID id, String name) {
    try {
      database
          .sql("UPDATE catalog.brands SET name = :name, version = version + 1 WHERE id = :id")
          .param("name", name)
          .param("id", id)
          .update();
      return true;
    } catch (DuplicateKeyException taken) {
      return false;
    }
  }

  public void delete(UUID id) {
    database.sql("DELETE FROM catalog.brands WHERE id = :id").param("id", id).update();
  }
}
