package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.Product;
import com.polluxkart.catalog.internal.Product.Status;
import com.polluxkart.catalog.internal.ProductSearch;
import com.polluxkart.catalog.internal.ProductSummary;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class Products {

  private static final String MATCHES =
      """
       WHERE (cast(:text AS text) IS NULL
              OR strpos(lower(product.name || ' ' || coalesce(product.model_number, '')), lower(:text)) > 0
              OR EXISTS (SELECT FROM catalog.skus
                          WHERE product_id = product.id AND code = upper(:text)))
         AND (cast(:status AS text) IS NULL OR product.status = :status)
         AND (cast(:category AS uuid) IS NULL OR product.category_id = :category)
         AND (cast(:brand AS uuid) IS NULL OR product.brand_id = :brand)
      """;

  private final JdbcClient database;
  private final Clock clock;

  Products(JdbcClient database, Clock clock) {
    this.database = database;
    this.clock = clock;
  }

  /** The newest first. */
  public List<ProductSummary> search(ProductSearch search, int size, long skipped) {
    return bound(
            search,
            """
            SELECT product.id, product.name, product.status,
                   category.name AS category, brand.name AS brand,
                   sku.count AS versions, sku.lowest AS lowest_price_paise, picture.picture_id AS picture
              FROM catalog.products product
              JOIN catalog.categories category ON category.id = product.category_id
              JOIN catalog.brands brand ON brand.id = product.brand_id
              CROSS JOIN LATERAL (SELECT count(*) AS count, min(price_paise) AS lowest
                                    FROM catalog.skus
                                   WHERE product_id = product.id AND is_active) sku
              LEFT JOIN LATERAL (SELECT picture_id FROM catalog.product_pictures
                                  WHERE product_id = product.id ORDER BY position LIMIT 1) picture ON TRUE
            """
                + MATCHES
                + " ORDER BY product.created_at DESC, product.id LIMIT :size OFFSET :skipped")
        .param("size", size)
        .param("skipped", skipped)
        .query(ProductSummary.class)
        .list();
  }

  public long count(ProductSearch search) {
    return bound(search, "SELECT count(*) FROM catalog.products product" + MATCHES)
        .query(Long.class)
        .single();
  }

  private JdbcClient.StatementSpec bound(ProductSearch search, String sql) {
    return database
        .sql(sql)
        .param("text", search.text())
        .param("status", search.status() == null ? null : search.status().name())
        .param("category", search.category())
        .param("brand", search.brand());
  }

  public Optional<Product> find(UUID id) {
    return database
        .sql("SELECT * FROM catalog.products WHERE id = :id")
        .param("id", id)
        .query(Products::product)
        .optional();
  }

  /** Only while it is on sale. */
  public Optional<Product> findShown(String slug) {
    return database
        .sql("SELECT * FROM catalog.products WHERE slug = :slug AND status = 'PUBLISHED'")
        .param("slug", slug)
        .query(Products::product)
        .optional();
  }

  /** Those of them that are on sale, in the order in which somebody asks for them. */
  public List<Product> findShown(List<String> slugs) {
    return database
        .sql(
            """
            SELECT * FROM catalog.products
             WHERE slug = ANY (cast(:slugs AS text[])) AND status = 'PUBLISHED'
             ORDER BY array_position(cast(:slugs AS text[]), slug)
            """)
        .param("slugs", slugs.toArray(String[]::new))
        .query(Products::product)
        .list();
  }

  /** Of those on sale, from A to Z. */
  public List<String> slugsShownAfter(String slug, int most) {
    return database
        .sql(
            """
            SELECT slug FROM catalog.products
             WHERE slug > :slug AND status = 'PUBLISHED' ORDER BY slug LIMIT :most
            """)
        .param("slug", slug)
        .param("most", most)
        .query(String.class)
        .list();
  }

  /**
   * The row stays as it is until the end of the transaction. Whoever changes a product or anything that
   * belongs to it takes this first, so two changes always happen one after the other.
   */
  public Optional<Product> findAndHold(UUID id) {
    return database
        .sql("SELECT * FROM catalog.products WHERE id = :id FOR UPDATE")
        .param("id", id)
        .query(Products::product)
        .optional();
  }

  /** As a draft. Returns nothing when another product has this slug, or the brand has this name. */
  public Optional<UUID> add(String slug, Product.Content content) {
    return with(
            content,
            database
                .sql(
                    """
                    INSERT INTO catalog.products
                           (slug, name, category_id, brand_id, model_number, description, warranty_months,
                            hsn_code, gst_rate_bps, country_of_origin, maker, pieces, created_at)
                    VALUES (:slug, :name, :category, :brand, :modelNumber, :description, :warrantyMonths,
                            :hsnCode, :gstRateBps, :countryOfOrigin, :maker, :pieces, :now)
                    ON CONFLICT DO NOTHING
                    RETURNING id
                    """)
                .param("slug", slug)
                .param("now", Timestamp.from(clock.instant())))
        .query(UUID.class)
        .optional();
  }

  /**
   * Returns false when the brand has another product with this name. PostgreSQL accepts nothing more in
   * this transaction then.
   */
  public boolean change(UUID id, Product.Content content) {
    try {
      with(
              content,
              database
                  .sql(
                      """
                      UPDATE catalog.products
                         SET name = :name, category_id = :category, brand_id = :brand,
                             model_number = :modelNumber, description = :description,
                             warranty_months = :warrantyMonths, hsn_code = :hsnCode,
                             gst_rate_bps = :gstRateBps, country_of_origin = :countryOfOrigin, maker = :maker,
                             pieces = :pieces
                       WHERE id = :id
                      """)
                  .param("id", id))
          .update();
      return true;
    } catch (DuplicateKeyException taken) {
      return false;
    }
  }

  /** After each change of the product or of anything that belongs to it. */
  public void countChange(UUID id) {
    database
        .sql("UPDATE catalog.products SET version = version + 1 WHERE id = :id")
        .param("id", id)
        .update();
  }

  public void move(UUID id, Status status) {
    database
        .sql(
            """
            UPDATE catalog.products
               SET status = :status,
                   published_at = CASE :status WHEN 'PUBLISHED' THEN coalesce(published_at, :now)
                                               ELSE published_at END
             WHERE id = :id
            """)
        .param("status", status.name())
        .param("now", Timestamp.from(clock.instant()))
        .param("id", id)
        .update();
  }

  /** Takes its versions and specifications with it. */
  public void delete(UUID id) {
    database.sql("DELETE FROM catalog.products WHERE id = :id").param("id", id).update();
  }

  public int countIn(UUID category) {
    return count("category_id", category);
  }

  public int countOf(UUID brand) {
    return count("brand_id", brand);
  }

  private int count(String column, UUID id) {
    return database
        .sql("SELECT count(*) FROM catalog.products WHERE " + column + " = :id")
        .param("id", id)
        .query(Integer.class)
        .single();
  }

  private static JdbcClient.StatementSpec with(
      Product.Content content, JdbcClient.StatementSpec statement) {
    return statement
        .param("name", content.name())
        .param("category", content.category())
        .param("brand", content.brand())
        .param("modelNumber", content.modelNumber())
        .param("description", content.description())
        .param("warrantyMonths", content.warrantyMonths())
        .param("hsnCode", content.hsnCode())
        .param("gstRateBps", content.gstRateBps())
        .param("countryOfOrigin", content.countryOfOrigin())
        .param("maker", content.maker())
        .param("pieces", content.pieces());
  }

  private static Product product(ResultSet row, int number) throws SQLException {
    Timestamp publishedAt = row.getTimestamp("published_at");
    return new Product(
        row.getObject("id", UUID.class),
        row.getString("slug"),
        Status.valueOf(row.getString("status")),
        new Product.Content(
            row.getString("name"),
            row.getObject("category_id", UUID.class),
            row.getObject("brand_id", UUID.class),
            row.getString("model_number"),
            row.getString("description"),
            row.getObject("warranty_months", Integer.class),
            row.getString("hsn_code"),
            row.getObject("gst_rate_bps", Integer.class),
            row.getString("country_of_origin"),
            row.getString("maker"),
            row.getInt("pieces")),
        row.getLong("version"),
        publishedAt == null ? null : publishedAt.toInstant());
  }
}
