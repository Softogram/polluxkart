package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.ShownProduct;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Products for other services, such as a wishlist: one query, however many. */
@Repository
public class ShownProducts {

  private final JdbcClient database;

  ShownProducts(JdbcClient database) {
    this.database = database;
  }

  /**
   * In the order of the ids. One that does not exist is left out. The price is that of a card in a list without
   * filters (#112): the lowest of the versions that are switched on, with the MRP of that one.
   */
  public List<ShownProduct> of(List<UUID> ids) {
    return database
        .sql(
            """
            SELECT product.id, product.status = 'PUBLISHED' AND offer.price_paise IS NOT NULL AS on_sale,
                   product.slug, product.name, brand.name AS brand,
                   offer.price_paise, offer.mrp_paise, coalesce(offer.several_prices, FALSE) AS several_prices,
                   offer.only_version, picture.picture_id AS picture, picture.alt
              FROM unnest(cast(:ids AS uuid[])) WITH ORDINALITY AS asked (id, place)
              JOIN catalog.products product ON product.id = asked.id
              JOIN catalog.brands brand ON brand.id = product.brand_id
              CROSS JOIN LATERAL (
                SELECT min(sku.price_paise) AS price_paise,
                       min(sku.price_paise) < max(sku.price_paise) AS several_prices,
                       (array_agg(sku.mrp_paise ORDER BY sku.price_paise, sku.position))[1] AS mrp_paise,
                       CASE WHEN count(*) = 1 THEN (array_agg(sku.id))[1] END AS only_version
                  FROM catalog.skus sku
                 WHERE sku.product_id = product.id AND sku.is_active) offer
              LEFT JOIN LATERAL (
                SELECT picture_id, alt FROM catalog.product_pictures picture
                 WHERE picture.product_id = product.id
                 ORDER BY picture.position
                 LIMIT 1) picture ON TRUE
             ORDER BY asked.place
            """)
        .param("ids", ids.toArray(UUID[]::new))
        .query(ShownProduct.class)
        .list();
  }
}
