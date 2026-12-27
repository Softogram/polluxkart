package com.polluxkart.catalog.internal.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Which product each version belongs to, and where a product's page is, whether it is on sale or not. */
@Repository
public class VersionOwners {

  /** One version and its product. */
  public record Owner(UUID sku, UUID product) {}

  private final JdbcClient database;

  VersionOwners(JdbcClient database) {
    this.database = database;
  }

  /** With one query. A version that catalog does not know is left out. */
  public List<Owner> of(List<UUID> skus) {
    return database
        .sql("SELECT id AS sku, product_id AS product FROM catalog.skus WHERE id = ANY(:skus)")
        .param("skus", skus.toArray(UUID[]::new))
        .query(Owner.class)
        .list();
  }

  /** The last part of the address of the product's page, which never changes. */
  public Optional<String> slugOf(UUID product) {
    return database
        .sql("SELECT slug FROM catalog.products WHERE id = :product")
        .param("product", product)
        .query(String.class)
        .optional();
  }
}
