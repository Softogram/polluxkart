package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * The migration of #161 (B3 of docs/design/test/issue-161-review-moderation.md), on a database of its own as #160 left
 * it. Nobody could decide about a review before, so a review that a laptop published or rejected by hand has no admin
 * and no reason: it waits again, and the new rules of the table then hold for every row.
 */
class ReviewModerationMigrationTest {

  /** The last migration of review before #161. */
  private static final String BEFORE = "20261227170000";

  @Test
  void aReviewDecidedBeforeAnyAdminCouldWaitsAgain() {
    String url = TestDatabase.createEmpty();
    List<String> others = new ArrayList<>(Migrations.SCHEMAS);
    others.remove("review");
    new Migrations("db/migration", others).run(url, TestDatabase.MIGRATOR_PASSWORD);
    Flyway.configure()
        .dataSource(url, "pk_migrator", TestDatabase.MIGRATOR_PASSWORD)
        .schemas("review")
        .locations("classpath:db/migration/review")
        .target(BEFORE)
        .load()
        .migrate();
    JdbcTemplate shop = new JdbcTemplate(new DriverManagerDataSource(url, "pk_app", TestDatabase.APP_PASSWORD));
    for (String status : List.of("PENDING", "PUBLISHED", "REJECTED")) {
      UUID order = UUID.randomUUID();
      UUID sku = UUID.randomUUID();
      UUID user = UUID.randomUUID();
      UUID product = UUID.randomUUID();
      shop.update(
          """
          INSERT INTO review.purchases (order_id, sku_id, user_id, product_id, version, delivered_at)
          VALUES (?, ?, ?, ?, 'Black', now() - interval '2 days')
          """,
          order,
          sku,
          user,
          product);
      shop.update(
          """
          INSERT INTO review.reviews (user_id, product_id, order_id, sku_id, rating, title, body, shown_as, status,
                                      written_at, changed_at, published_at)
          VALUES (?, ?, ?, ?, 2, 'A title', 'A text.', 'Reader', ?, now() - interval '1 day',
                  now() - interval '1 day', CASE WHEN ? = 'PUBLISHED' THEN now() END)
          """,
          user,
          product,
          order,
          sku,
          status,
          status);
    }

    new Migrations().run(url, TestDatabase.MIGRATOR_PASSWORD);

    assertThat(
            shop.queryForList(
                """
                SELECT status || ' revision ' || revision || ', published ' || coalesce(published_at::text, 'never')
                       || ', reason ' || coalesce(rejection_reason, 'none')
                       || ', decided ' || coalesce(decided_at::text || ' by ' || decided_by, 'never')
                  FROM review.reviews
                """,
                String.class))
        .containsExactly(
            "PENDING revision 1, published never, reason none, decided never",
            "PENDING revision 1, published never, reason none, decided never",
            "PENDING revision 1, published never, reason none, decided never");
  }
}
