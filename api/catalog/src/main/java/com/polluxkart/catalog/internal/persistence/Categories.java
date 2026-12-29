package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.Category;
import com.polluxkart.catalog.internal.CategoryIcon;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Repository;

@Repository
public class Categories {

  /** Something is on sale in it, or in one that stands inside it. */
  private static final String SHOWN =
      """
      EXISTS (SELECT FROM catalog.products product
                JOIN catalog.categories own ON own.id = product.category_id
               WHERE product.status = 'PUBLISHED' AND category.id IN (own.id, own.parent_id))""";

  private final JdbcClient database;

  Categories(JdbcClient database) {
    this.database = database;
  }

  public List<Category> all() {
    return database
        .sql("SELECT * FROM catalog.categories ORDER BY lower(name), id")
        .query(Categories::category)
        .list();
  }

  /** The row stays as it is until the end of the transaction, so a decision about it stays true. */
  public Optional<Category> findAndHold(UUID id) {
    return database
        .sql("SELECT * FROM catalog.categories WHERE id = :id FOR UPDATE")
        .param("id", id)
        .query(Categories::category)
        .optional();
  }

  public Optional<Category> find(UUID id) {
    return database
        .sql("SELECT * FROM catalog.categories WHERE id = :id")
        .param("id", id)
        .query(Categories::category)
        .optional();
  }

  /** Returns nothing when another category has this slug. */
  public Optional<UUID> add(String slug, Category.Content content) {
    var statement =
        database
            .sql(
                """
                INSERT INTO catalog.categories (slug, name, parent_id, hsn_code, gst_rate_bps)
                VALUES (:slug, :name, :parent, :hsnCode, :gstRateBps)
                ON CONFLICT (slug) DO NOTHING
                RETURNING id
                """)
            .param("slug", slug);
    return with(content, statement).query(UUID.class).optional();
  }

  public void change(UUID id, Category.Content content) {
    var statement =
        database
            .sql(
                """
                UPDATE catalog.categories
                   SET name = :name, parent_id = :parent, hsn_code = :hsnCode,
                       gst_rate_bps = :gstRateBps, version = version + 1
                 WHERE id = :id
                """)
            .param("id", id);
    with(content, statement).update();
  }

  /**
   * Those with something on sale, in them or inside them, each with that number, in one query. A product stands
   * in exactly one category, so the sum of the numbers of a category and those inside it counts it once.
   */
  public List<Category.Shown> shown() {
    return database
        .sql(
            """
            WITH on_sale AS (
              SELECT category_id, count(*) AS products
                FROM catalog.products WHERE status = 'PUBLISHED' GROUP BY category_id
            ), counted AS (
              SELECT category.*,
                     (SELECT cast(coalesce(sum(on_sale.products), 0) AS bigint)
                        FROM on_sale JOIN catalog.categories own ON own.id = on_sale.category_id
                       WHERE category.id IN (own.id, own.parent_id)) AS products
                FROM catalog.categories category
            )
            SELECT * FROM counted WHERE products > 0 ORDER BY lower(name), id
            """)
        .query((row, number) -> new Category.Shown(category(row, number), row.getLong("products")))
        .list();
  }

  /** Counts its version up, as {@link #change} does, because both stand on one page. */
  public void changeLook(UUID id, Category.Look look) {
    database
        .sql(
            """
            UPDATE catalog.categories
               SET icon = :icon, picture_id = :picture, version = version + 1
             WHERE id = :id
            """)
        .param("id", id)
        .param("icon", look.icon() == null ? null : look.icon().name())
        .param("picture", look.picture())
        .update();
  }

  /** Only if something is on sale in it or inside it. */
  public Optional<Category> findShown(String slug) {
    return database
        .sql("SELECT * FROM catalog.categories category WHERE slug = :slug AND " + SHOWN)
        .param("slug", slug)
        .query(Categories::category)
        .optional();
  }

  /** The last parts of the web addresses of those whose lists name this brand now. */
  public List<String> slugsWith(UUID brand) {
    return database
        .sql(
            """
            SELECT slug FROM catalog.categories category
             WHERE EXISTS (SELECT FROM catalog.products product
                             JOIN catalog.categories own ON own.id = product.category_id
                            WHERE product.brand_id = :brand AND product.status = 'PUBLISHED'
                              AND category.id IN (own.id, own.parent_id))
            """)
        .param("brand", brand)
        .query(String.class)
        .list();
  }

  public boolean holdsOthers(UUID id) {
    return database
        .sql("SELECT EXISTS (SELECT FROM catalog.categories WHERE parent_id = :id)")
        .param("id", id)
        .query(Boolean.class)
        .single();
  }

  /** Takes its specifications with it. */
  public void delete(UUID id) {
    database.sql("DELETE FROM catalog.categories WHERE id = :id").param("id", id).update();
  }

  private static StatementSpec with(Category.Content content, StatementSpec statement) {
    return statement
        .param("name", content.name())
        .param("parent", content.parent())
        .param("hsnCode", content.hsnCode())
        .param("gstRateBps", content.gstRateBps());
  }

  private static Category category(ResultSet row, int number) throws SQLException {
    return new Category(
        row.getObject("id", UUID.class),
        row.getString("slug"),
        row.getLong("version"),
        new Category.Content(
            row.getString("name"),
            row.getObject("parent_id", UUID.class),
            row.getString("hsn_code"),
            row.getObject("gst_rate_bps", Integer.class)),
        new Category.Look(
            row.getString("icon") == null ? null : CategoryIcon.valueOf(row.getString("icon")),
            row.getObject("picture_id", UUID.class)));
  }
}
