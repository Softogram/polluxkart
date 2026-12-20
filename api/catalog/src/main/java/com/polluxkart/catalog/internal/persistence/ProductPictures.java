package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.ProductPicture;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Which pictures each product has. */
@Repository
public class ProductPictures {

  private final JdbcClient database;

  ProductPictures(JdbcClient database) {
    this.database = database;
  }

  /** In the order in which shoppers see them. */
  public List<ProductPicture> of(UUID product) {
    return database
        .sql(
            """
            SELECT picture_id AS picture, alt, field_id AS field, value
              FROM catalog.product_pictures WHERE product_id = :product ORDER BY position
            """)
        .param("product", product)
        .query(ProductPicture.class)
        .list();
  }

  /** In place of all that it had before. */
  public void replace(UUID product, List<ProductPicture> pictures) {
    database
        .sql("DELETE FROM catalog.product_pictures WHERE product_id = :product")
        .param("product", product)
        .update();
    int position = 1;
    for (ProductPicture picture : pictures) {
      database
          .sql(
              """
              INSERT INTO catalog.product_pictures (product_id, position, picture_id, alt, field_id, value)
              VALUES (:product, :position, :picture, :alt, :field, :value)
              """)
          .param("product", product)
          .param("position", position++)
          .param("picture", picture.picture())
          .param("alt", picture.alt())
          .param("field", picture.field())
          .param("value", picture.value())
          .update();
    }
  }
}
