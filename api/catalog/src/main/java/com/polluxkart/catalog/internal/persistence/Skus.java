package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.Sku;
import com.polluxkart.shared.Money;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The versions of products. */
@Repository
public class Skus {

  private record Option(UUID sku, UUID field, String value) {}

  private final JdbcClient database;

  Skus(JdbcClient database) {
    this.database = database;
  }

  /** In the order in which they were added. Two queries, however many there are. */
  public List<Sku> of(UUID product) {
    Map<UUID, Map<UUID, String>> options = new HashMap<>();
    database
        .sql(
            """
            SELECT sku_id AS sku, field_id AS field, value
              FROM catalog.sku_options JOIN catalog.skus sku ON sku.id = sku_id
             WHERE sku.product_id = :product
            """)
        .param("product", product)
        .query(Option.class)
        .list()
        .forEach(
            option ->
                options
                    .computeIfAbsent(option.sku(), sku -> new HashMap<>())
                    .put(option.field(), option.value()));
    return database
        .sql("SELECT * FROM catalog.skus WHERE product_id = :product ORDER BY position")
        .param("product", product)
        .query(
            (row, number) -> {
              UUID id = row.getObject("id", UUID.class);
              return new Sku(
                  id,
                  new Sku.Content(
                      row.getString("code"),
                      new Money(row.getLong("mrp_paise")),
                      new Money(row.getLong("price_paise")),
                      row.getObject("weight_grams", Integer.class),
                      row.getBoolean("is_active"),
                      Map.copyOf(options.getOrDefault(id, Map.of()))));
            })
        .list();
  }

  /** As the last one. Returns nothing when any SKU of the shop has this code. */
  public Optional<UUID> add(UUID product, Sku.Content content) {
    Optional<UUID> added =
        with(
                content,
                database
                    .sql(
                        """
                        INSERT INTO catalog.skus
                               (product_id, code, mrp_paise, price_paise, weight_grams, is_active, position)
                        SELECT :product, :code, :mrp, :price, :weightGrams, :active,
                               coalesce(max(position), 0) + 1
                          FROM catalog.skus WHERE product_id = :product
                        ON CONFLICT (code) DO NOTHING
                        RETURNING id
                        """)
                    .param("product", product))
            .query(UUID.class)
            .optional();
    added.ifPresent(id -> addOptions(id, content.options()));
    return added;
  }

  /**
   * Returns false when another SKU of the shop has this code. PostgreSQL accepts nothing more in this
   * transaction then.
   */
  public boolean change(UUID id, Sku.Content content) {
    try {
      with(
              content,
              database
                  .sql(
                      """
                      UPDATE catalog.skus
                         SET code = :code, mrp_paise = :mrp, price_paise = :price,
                             weight_grams = :weightGrams, is_active = :active
                       WHERE id = :id
                      """)
                  .param("id", id))
          .update();
    } catch (DuplicateKeyException taken) {
      return false;
    }
    database.sql("DELETE FROM catalog.sku_options WHERE sku_id = :id").param("id", id).update();
    addOptions(id, content.options());
    return true;
  }

  public void delete(UUID id) {
    database.sql("DELETE FROM catalog.skus WHERE id = :id").param("id", id).update();
  }

  private void addOptions(UUID sku, Map<UUID, String> options) {
    options.forEach(
        (field, value) ->
            database
                .sql(
                    """
                    INSERT INTO catalog.sku_options (sku_id, field_id, value)
                    VALUES (:sku, :field, :value)
                    """)
                .param("sku", sku)
                .param("field", field)
                .param("value", value)
                .update());
  }

  private static JdbcClient.StatementSpec with(
      Sku.Content content, JdbcClient.StatementSpec statement) {
    return statement
        .param("code", content.code())
        .param("mrp", content.mrp().paise())
        .param("price", content.price().paise())
        .param("weightGrams", content.weightGrams())
        .param("active", content.active());
  }
}
