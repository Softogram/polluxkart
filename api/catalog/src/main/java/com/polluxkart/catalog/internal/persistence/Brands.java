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

  private static final String SHOWN =
      """
      EXISTS (SELECT FROM catalog.products WHERE brand_id = brand.id AND status = 'PUBLISHED')""";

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

  /** Those with something on sale. */
  public List<Brand> shown() {
    return database
        .sql("SELECT * FROM catalog.brands brand WHERE " + SHOWN + " ORDER BY lower(name), id")
        .query(Brand.class)
        .list();
  }

  /** The last parts of the web addresses of those whose lists name this category now. */
  public List<String> slugsWith(UUID category) {
    return database
        .sql(
            """
            SELECT slug FROM catalog.brands brand
             WHERE EXISTS (SELECT FROM catalog.products
                            WHERE brand_id = brand.id AND category_id = :category
                              AND status = 'PUBLISHED')
            """)
        .param("category", category)
        .query(String.class)
        .list();
  }

  public Optional<Brand> find(UUID id) {
    return database
        .sql("SELECT * FROM catalog.brands WHERE id = :id")
        .param("id", id)
        .query(Brand.class)
        .optional();
  }

  /** Only if something of it is on sale. */
  public Optional<Brand> findShown(String slug) {
    return database
        .sql("SELECT * FROM catalog.brands brand WHERE slug = :slug AND " + SHOWN)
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
