package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.SpecField;
import com.polluxkart.catalog.internal.SpecValue;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** What is known about products. */
@Repository
public class Specs {

  private final JdbcClient database;

  Specs(JdbcClient database) {
    this.database = database;
  }

  /** In the order of the fields, which shoppers see. */
  public List<SpecValue> of(UUID product) {
    return database
        .sql(
            """
            SELECT spec.field_id AS field, spec.text, spec.number, spec.yes_no
              FROM catalog.product_specs spec JOIN catalog.spec_fields field ON field.id = spec.field_id
             WHERE spec.product_id = :product
             ORDER BY field.position
            """)
        .param("product", product)
        .query(SpecValue.class)
        .list();
  }

  /** What is known about one of several products. */
  public record Known(UUID product, SpecValue value) {}

  /**
   * With one query, however many there are. What makes versions, such as the storage, is there once for each
   * choice that somebody can buy.
   */
  public List<Known> ofEach(List<UUID> products) {
    return database
        .sql(
            """
            SELECT product_id, field_id, text, number, yes_no
              FROM catalog.product_specs WHERE product_id = ANY (cast(:products AS uuid[]))
            UNION ALL
            SELECT DISTINCT sku.product_id, option.field_id, option.value, cast(NULL AS numeric),
                   cast(NULL AS boolean)
              FROM catalog.skus sku JOIN catalog.sku_options option ON option.sku_id = sku.id
             WHERE sku.product_id = ANY (cast(:products AS uuid[])) AND sku.is_active
            """)
        .param("products", products.toArray(UUID[]::new))
        .query(
            (row, number) ->
                new Known(
                    row.getObject("product_id", UUID.class),
                    new SpecValue(
                        row.getObject("field_id", UUID.class),
                        row.getString("text"),
                        row.getBigDecimal("number"),
                        row.getObject("yes_no", Boolean.class))))
        .list();
  }

  /** In place of all that were known before. */
  public void replace(UUID product, List<SpecValue> values) {
    database
        .sql("DELETE FROM catalog.product_specs WHERE product_id = :product")
        .param("product", product)
        .update();
    for (SpecValue value : values) {
      database
          .sql(
              """
              INSERT INTO catalog.product_specs (product_id, field_id, text, number, yes_no)
              VALUES (:product, :field, :text, :number, :yesNo)
              """)
          .param("product", product)
          .param("field", value.field())
          .param("text", value.text())
          .param("number", value.number())
          .param("yesNo", value.yesNo())
          .update();
    }
  }

  /** Whether any product, one of its versions or one of its pictures says something about this. */
  public boolean areKnownFor(UUID field) {
    return database
        .sql(
            """
            SELECT EXISTS (SELECT FROM catalog.product_specs WHERE field_id = :field)
                OR EXISTS (SELECT FROM catalog.sku_options WHERE field_id = :field)
                OR EXISTS (SELECT FROM catalog.product_pictures WHERE field_id = :field)
            """)
        .param("field", field)
        .query(Boolean.class)
        .single();
  }

  /** The answers from its list that products, their versions or their pictures have. */
  public Set<String> choicesInUse(SpecField field) {
    if (field.kind() != SpecField.Kind.CHOICE) {
      return Set.of();
    }
    return Set.copyOf(
        database
            .sql(
                """
                SELECT text FROM catalog.product_specs WHERE field_id = :field
                UNION
                SELECT value FROM catalog.sku_options WHERE field_id = :field
                UNION
                SELECT value FROM catalog.product_pictures WHERE field_id = :field
                """)
            .param("field", field.id())
            .query(String.class)
            .list());
  }
}
