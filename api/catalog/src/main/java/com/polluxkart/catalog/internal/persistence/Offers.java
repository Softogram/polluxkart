package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.Countries;
import com.polluxkart.catalog.internal.Filters;
import com.polluxkart.catalog.internal.Filters.Option;
import com.polluxkart.catalog.internal.ListOrder;
import com.polluxkart.catalog.internal.ListSummary;
import com.polluxkart.catalog.internal.Price;
import com.polluxkart.catalog.internal.ProductCard;
import com.polluxkart.shared.Money;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Repository;

/**
 * What shoppers find in a list. Every query here looks at all versions on sale in that list, and notes for
 * each the filters that it misses:
 *
 * <ul>
 *   <li>A product is found when one of its versions misses nothing. So a blue phone and a phone with 256 GB
 *       are not enough for somebody who wants a blue one with 256 GB.
 *   <li>The number beside "Samsung" counts the products with a version that misses nothing, or only the
 *       filter by brand. That is what a shopper sees who chooses Samsung instead.
 * </ul>
 */
@Repository
public class Offers {

  /**
   * Which products a list holds before anybody filters it.
   *
   * @param condition never holds anything that somebody typed
   * @param id of the category or the brand
   * @param found by a search, the best match first
   */
  public record Scope(String condition, @Nullable UUID id, List<UUID> found) {

    public static Scope ofTheWholeShop() {
      return new Scope("TRUE", null, List.of());
    }

    /** Also the products of the categories inside it. */
    public static Scope ofCategory(UUID id) {
      return new Scope(
          "product.category_id IN (SELECT id FROM catalog.categories WHERE :scope IN (id, parent_id))",
          id,
          List.of());
    }

    public static Scope ofBrand(UUID id) {
      return new Scope("product.brand_id = :scope", id, List.of());
    }

    public static Scope ofSearch(List<UUID> found) {
      return new Scope("product.id = ANY (cast(:found AS uuid[]))", null, found);
    }
  }

  /** A value as the text that stands in the address of a list, such as "6.1" or "true". */
  private static final String SPEC_VALUE =
      "coalesce(spec.text, cast(trim_scale(spec.number) AS text), cast(spec.yes_no AS text))";

  /** A specification that the category does not have is missed by every product. */
  private static final String OFFERS =
      """
      WITH chosen AS MATERIALIZED (
        SELECT wish.filter, field.id AS field, field.is_variant, array_agg(wish.value) AS values
          FROM unnest(cast(:specs AS text[]), cast(:specValues AS text[])) AS wish (filter, value)
          LEFT JOIN catalog.spec_fields field
                 ON field.category_id = :scope AND field.filterable AND 'spec:' || field.key = wish.filter
         GROUP BY wish.filter, field.id
      ), product AS MATERIALIZED (
        SELECT product.id, product.brand_id, product.category_id, product.country_of_origin AS country,
               CASE WHEN brand.slug <> ALL (cast(:brands AS text[]))
                    THEN ARRAY['brand'] ELSE '{}' END
               || CASE WHEN category.slug <> ALL (cast(:categories AS text[]))
                       THEN ARRAY['category'] ELSE '{}' END
               || CASE WHEN product.country_of_origin <> ALL (cast(:countries AS text[]))
                       THEN ARRAY['country'] ELSE '{}' END
               || ARRAY(SELECT filter FROM chosen
                         WHERE is_variant IS NOT TRUE
                           AND NOT EXISTS (SELECT FROM catalog.product_specs spec
                                            WHERE spec.product_id = product.id
                                              AND spec.field_id = chosen.field
                                              AND <spec value> = ANY (chosen.values))) AS missed
          FROM catalog.products product
          JOIN catalog.brands brand ON brand.id = product.brand_id
          JOIN catalog.categories category ON category.id = product.category_id
         WHERE product.status = 'PUBLISHED' AND <scope>
      ), offer AS MATERIALIZED (
        SELECT product.id AS product, product.brand_id, product.category_id, product.country,
               sku.id AS sku, sku.price_paise, sku.mrp_paise, sku.position,
               product.missed
               || CASE WHEN sku.price_paise < cast(:lowest AS bigint)
                         OR sku.price_paise > cast(:highest AS bigint)
                       THEN ARRAY['price'] ELSE '{}' END
               || ARRAY(SELECT filter FROM chosen
                         WHERE is_variant
                           AND NOT EXISTS (SELECT FROM catalog.sku_options option
                                            WHERE option.sku_id = sku.id
                                              AND option.field_id = chosen.field
                                              AND option.value = ANY (chosen.values))) AS missed
          FROM product JOIN catalog.skus sku ON sku.product_id = product.id AND sku.is_active
      )
      """
          .replace("<spec value>", SPEC_VALUE);

  private final JdbcClient database;

  Offers(JdbcClient database) {
    this.database = database;
  }

  public ListSummary summary(Scope scope, Filters filters) {
    return statement(
            scope,
            filters,
            """
            SELECT count(DISTINCT product) FILTER (WHERE missed = '{}') AS products,
                   min(price_paise) FILTER (WHERE missed <@ ARRAY['price']) AS lowest,
                   max(price_paise) FILTER (WHERE missed <@ ARRAY['price']) AS highest
              FROM offer
            """)
        .query(ListSummary.class)
        .single();
  }

  /**
   * One page of the products that fit. Each shows the picture of a chosen version, such as a blue one, or
   * its first picture.
   *
   * @param order null for the best match first. Where nobody searched, that is the newest
   */
  public List<ProductCard> page(
      Scope scope, Filters filters, @Nullable ListOrder order, int size, long skipped) {
    String first =
        switch (order) {
          case null -> "match.place, ";
          case NEWEST -> "";
          case PRICE_ASC -> "card.price_paise, ";
          case PRICE_DESC -> "card.price_paise DESC, ";
          case COUNTRY ->
              "array_position(cast(:countriesByName AS text[]), product.country_of_origin), ";
        };
    return statement(
            scope,
            filters,
            """
            , card AS (
              SELECT product, min(price_paise) AS price_paise,
                     min(price_paise) < max(price_paise) AS several_prices,
                     (array_agg(mrp_paise ORDER BY price_paise, position))[1] AS mrp_paise,
                     CASE WHEN count(*) = 1 THEN (array_agg(sku))[1] END AS only_version
                FROM offer WHERE missed = '{}' GROUP BY product
            ), page AS (
              SELECT card.*, product.slug, product.name, product.brand_id, product.category_id,
                     product.country_of_origin,
                     row_number() OVER (ORDER BY <first>product.published_at DESC, product.id DESC) AS place
                FROM card
                JOIN catalog.products product ON product.id = card.product
                LEFT JOIN unnest(cast(:found AS uuid[])) WITH ORDINALITY AS match (product, place)
                       ON match.product = card.product
               ORDER BY place LIMIT :size OFFSET :skipped
            )
            SELECT page.*, brand.name AS brand, category.slug AS category, category.name AS category_name,
                   picture.picture_id, picture.alt
              FROM page
              JOIN catalog.brands brand ON brand.id = page.brand_id
              JOIN catalog.categories category ON category.id = page.category_id
              CROSS JOIN LATERAL (
                SELECT picture_id, alt FROM catalog.product_pictures picture
                 WHERE product_id = page.product
                 ORDER BY EXISTS (SELECT FROM chosen WHERE chosen.field = picture.field_id
                                                       AND picture.value = ANY (chosen.values)) DESC,
                          position
                 LIMIT 1) picture
             ORDER BY page.place
            """
                .replace("<first>", first))
        .param("countriesByName", Countries.BY_NAME.toArray(String[]::new))
        .param("size", size)
        .param("skipped", skipped)
        .query(
            (row, number) ->
                new ProductCard(
                    row.getObject("product", UUID.class),
                    row.getString("slug"),
                    row.getString("name"),
                    row.getString("brand"),
                    new ProductCard.Category(
                        row.getString("category"), row.getString("category_name")),
                    row.getString("country_of_origin"),
                    new Price(
                        new Money(row.getLong("price_paise")), new Money(row.getLong("mrp_paise"))),
                    row.getBoolean("several_prices"),
                    row.getObject("only_version", UUID.class),
                    row.getObject("picture_id", UUID.class),
                    row.getString("alt")))
        .list();
  }

  /** Every choice that a product of the list has, also when no product fits it together with the others. */
  public List<Option> options(Scope scope, Filters filters) {
    return statement(
            scope,
            filters,
            """
            , known AS (
              SELECT DISTINCT product, missed, brand_id, category_id, country FROM offer
            ), answer AS (
              SELECT product, missed, 'brand' AS filter, brand.slug AS value, brand.name
                FROM known JOIN catalog.brands brand ON brand.id = brand_id
              UNION ALL
              SELECT product, missed, 'category', category.slug, category.name
                FROM known JOIN catalog.categories category ON category.id = category_id
              UNION ALL
              SELECT product, missed, 'country', country, NULL FROM known
              UNION ALL
              SELECT product, missed, 'spec:' || field.key, option.value, NULL
                FROM offer
                JOIN catalog.sku_options option ON option.sku_id = sku
                JOIN catalog.spec_fields field
                  ON field.id = option.field_id AND field.category_id = :scope AND field.filterable
              UNION ALL
              SELECT product, missed, 'spec:' || field.key, <spec value>, NULL
                FROM known
                JOIN catalog.product_specs spec ON spec.product_id = product
                JOIN catalog.spec_fields field
                  ON field.id = spec.field_id AND field.category_id = :scope AND field.filterable
            )
            SELECT filter, value, name,
                   count(DISTINCT product) FILTER (WHERE missed <@ ARRAY[filter]) AS products
              FROM answer GROUP BY filter, value, name ORDER BY lower(name), value
            """
                .replace("<spec value>", SPEC_VALUE))
        .query(Option.class)
        .list();
  }

  private StatementSpec statement(Scope scope, Filters filters, String rest) {
    var chosen = filters.chosen();
    var specs = new ArrayList<String>();
    var specValues = new ArrayList<String>();
    chosen.forEach(
        (filter, values) -> {
          if (filter.startsWith(Filters.SPEC)) {
            specs.addAll(Collections.nCopies(values.size(), filter));
            specValues.addAll(values);
          }
        });
    return database
        .sql(OFFERS.replace("<scope>", scope.condition) + rest)
        .param("scope", scope.id)
        .param("found", scope.found.toArray(UUID[]::new))
        .param("brands", array(chosen.get(Filters.BRAND)))
        .param("categories", array(chosen.get(Filters.CATEGORY)))
        .param("countries", array(chosen.get(Filters.COUNTRY)))
        .param("specs", array(specs))
        .param("specValues", array(specValues))
        .param("lowest", paise(filters.lowest()))
        .param("highest", paise(filters.highest()));
  }

  private static String @Nullable [] array(@Nullable List<String> values) {
    return values == null ? null : values.toArray(String[]::new);
  }

  private static @Nullable Long paise(@Nullable Money amount) {
    return amount == null ? null : amount.paise();
  }
}
