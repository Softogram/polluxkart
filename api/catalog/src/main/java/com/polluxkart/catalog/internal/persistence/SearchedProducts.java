package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.SearchText;
import com.polluxkart.catalog.internal.SearchText.Word;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Finds products by what somebody typed. Each product gets one text with all the words that lead to it, in
 * the form of {@link SearchText}. PostgreSQL's own search for texts is not used, because it finds neither
 * "sma566b" for an SM-A566B nor "one plus" for OnePlus.
 */
@Repository
public class SearchedProducts {

  /**
   * "names" is what a product is called, and "others" what else leads to it. What stands behind "for" only
   * says what it belongs to: a case for a Galaxy A56 is no Galaxy A56. "joined" has the same without
   * spaces, so "SMA566B" finds an SM-A566B.
   */
  private static final String DOCUMENTS =
      """
      WITH document AS MATERIALIZED (
        SELECT product.id, product.published_at,
               brand.words || split_part(product.words, ' for ', 1) || ' ' || product.model_words AS names,
               product.words || category.words || coalesce(parent.words, '') || version.words AS others,
               concat_ws(' ', '', replace(brand.words || product.words, ' ', ''),
                         replace(product.words, ' ', ''), replace(product.model_words, ' ', ''),
                         replace(category.words, ' ', ''), replace(parent.words, ' ', ''),
                         version.codes, '') AS joined
          FROM catalog.products product
          JOIN catalog.brands brand ON brand.id = product.brand_id
          JOIN catalog.categories category ON category.id = product.category_id
          LEFT JOIN catalog.categories parent ON parent.id = category.parent_id
          JOIN (
            SELECT sku.product_id, string_agg(sku.words || coalesce(choice.words, ''), '') AS words,
                   string_agg(replace(sku.words, ' ', ''), ' ') AS codes
              FROM catalog.skus sku
              LEFT JOIN (SELECT sku_id, string_agg(words, '') AS words
                           FROM catalog.sku_options GROUP BY sku_id) choice ON choice.sku_id = sku.id
             WHERE sku.is_active GROUP BY sku.product_id) version ON version.product_id = product.id
         WHERE product.status = 'PUBLISHED'
      )
      """;

  private final JdbcClient database;

  SearchedProducts(JdbcClient database) {
    this.database = database;
  }

  /**
   * The best match first: what has exactly this name, model number or code, then what begins with it, so
   * that a phone comes before its cases. After that, whole words count more than beginnings, and the name
   * more than the category. Of equals, the newest comes first.
   */
  public List<UUID> find(SearchText text) {
    if (text.words().isEmpty()) {
      return List.of();
    }
    return database
        .sql(
            DOCUMENTS
                + """
                , word AS MATERIALIZED (
                  SELECT text, string_to_array(patterns, '|') AS patterns
                    FROM unnest(cast(:words AS text[]), cast(:patterns AS text[])) AS word (text, patterns)
                )
                SELECT id FROM document
                 WHERE NOT EXISTS (SELECT FROM word
                                    WHERE names || others || joined NOT LIKE ALL (patterns))
                 ORDER BY joined LIKE '% ' || :joined || ' %' DESC,
                          joined LIKE '% ' || :joined || '%' DESC,
                          (SELECT sum(CASE WHEN names LIKE '% ' || text || ' %' THEN 3
                                           WHEN names LIKE ANY (patterns) THEN 2 ELSE 1 END)
                             FROM word) DESC,
                          published_at DESC, id DESC
                """)
        .param("joined", text.joined())
        .param("words", text.words().stream().map(Word::text).toArray(String[]::new))
        .param(
            "patterns",
            text.words().stream()
                .map(word -> String.join("|", word.patterns()))
                .toArray(String[]::new))
        .query(UUID.class)
        .list();
  }

  /**
   * Every word that leads to something on sale, and how often it is there. No numbers, because those are
   * never corrected.
   */
  public Map<String, Long> knownWords() {
    record Known(String word, long times) {}
    return database
        .sql(
            DOCUMENTS
                + """
                SELECT word, count(*) AS times
                  FROM document, string_to_table(names || others, ' ') AS word
                 WHERE word ~ '^[a-z]{3,}$' GROUP BY word
                """)
        .query(Known.class)
        .list()
        .stream()
        .collect(Collectors.toMap(Known::word, Known::times));
  }
}
