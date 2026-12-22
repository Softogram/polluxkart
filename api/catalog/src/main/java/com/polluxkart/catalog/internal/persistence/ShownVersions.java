package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.ShownVersion;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Versions for other services, such as a cart: one query for what each is, one for its choices. */
@Repository
public class ShownVersions {

  private final JdbcClient database;

  ShownVersions(JdbcClient database) {
    this.database = database;
  }

  /**
   * In the order of the ids. One that does not exist is left out. The picture follows the same rule as that of a
   * card in a list (#112): the first one that shows a choice of the version, or else the first one.
   */
  public List<ShownVersion> of(List<UUID> ids) {
    return database
        .sql(
            """
            SELECT sku.id, sku.is_active AND product.status = 'PUBLISHED' AS on_sale,
                   product.slug, product.name, brand.name AS brand, sku.price_paise, sku.mrp_paise,
                   picture.picture_id AS picture, picture.alt, product.hsn_code, product.gst_rate_bps
              FROM unnest(cast(:ids AS uuid[])) WITH ORDINALITY AS asked (id, place)
              JOIN catalog.skus sku ON sku.id = asked.id
              JOIN catalog.products product ON product.id = sku.product_id
              JOIN catalog.brands brand ON brand.id = product.brand_id
              LEFT JOIN LATERAL (
                SELECT picture_id, alt FROM catalog.product_pictures picture
                 WHERE picture.product_id = product.id
                 ORDER BY EXISTS (SELECT FROM catalog.sku_options option
                                   WHERE option.sku_id = sku.id AND option.field_id = picture.field_id
                                     AND option.value = picture.value) DESC,
                          picture.position
                 LIMIT 1) picture ON TRUE
             ORDER BY asked.place
            """)
        .param("ids", ids.toArray(UUID[]::new))
        .query(ShownVersion.class)
        .list();
  }

  /**
   * The choices of these versions, in the order of the fields of their category. A version holds a choice only for
   * a field that makes versions ({@code Skus}).
   */
  public List<ShownVersion.Choice> choicesOf(List<UUID> ids) {
    return database
        .sql(
            """
            SELECT option.sku_id AS sku, field.key, option.value
              FROM catalog.sku_options option
              JOIN catalog.skus sku ON sku.id = option.sku_id
              JOIN catalog.products product ON product.id = sku.product_id
              JOIN catalog.spec_fields field
                ON field.id = option.field_id AND field.category_id = product.category_id
             WHERE option.sku_id = ANY (cast(:ids AS uuid[]))
             ORDER BY option.sku_id, field.position
            """)
        .param("ids", ids.toArray(UUID[]::new))
        .query(ShownVersion.Choice.class)
        .list();
  }
}
