package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.SpecField;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Repository;

/** Each query asks for the category too, because both stand in the address that an admin calls. */
@Repository
public class SpecFields {

  private final JdbcClient database;

  SpecFields(JdbcClient database) {
    this.database = database;
  }

  /** In the order that shoppers see. */
  public List<SpecField> of(UUID category) {
    return database
        .sql("SELECT * FROM catalog.spec_fields WHERE category_id = :category ORDER BY position")
        .param("category", category)
        .query(SpecFields::specField)
        .list();
  }

  public Optional<SpecField> find(UUID category, UUID id) {
    return database
        .sql("SELECT * FROM catalog.spec_fields WHERE id = :id AND category_id = :category")
        .param("id", id)
        .param("category", category)
        .query(SpecFields::specField)
        .optional();
  }

  /** As the last one. Returns nothing when the category has this key already. */
  public Optional<UUID> add(
      UUID category, String key, SpecField.Kind kind, SpecField.Content content) {
    var statement =
        database
            .sql(
                """
                INSERT INTO catalog.spec_fields
                       (category_id, key, kind, label, group_name, unit, choices, filterable,
                        comparable, is_variant, position)
                SELECT :category, :key, :kind, :label, :group, :unit, :choices, :filterable,
                       :comparable, :variant, coalesce(max(position), 0) + 1
                  FROM catalog.spec_fields WHERE category_id = :category
                ON CONFLICT (category_id, key) DO NOTHING
                RETURNING id
                """)
            .param("category", category)
            .param("key", key)
            .param("kind", kind.name());
    return with(content, statement).query(UUID.class).optional();
  }

  public void change(UUID id, SpecField.Content content) {
    var statement =
        database
            .sql(
                """
                UPDATE catalog.spec_fields
                   SET label = :label, group_name = :group, unit = :unit, choices = :choices,
                       filterable = :filterable, comparable = :comparable, is_variant = :variant,
                       version = version + 1
                 WHERE id = :id
                """)
            .param("id", id);
    with(content, statement).update();
  }

  /** Changes places with the one above. The first one stays where it is. */
  public void moveUp(UUID category, UUID id) {
    database
        .sql(
            """
            WITH this AS (SELECT position FROM catalog.spec_fields
                           WHERE id = :id AND category_id = :category),
                 above AS (SELECT max(position) AS position FROM catalog.spec_fields
                            WHERE category_id = :category
                              AND position < (SELECT position FROM this))
            UPDATE catalog.spec_fields field
               SET position = CASE field.position WHEN this.position THEN above.position
                                                  ELSE this.position END
              FROM this, above
             WHERE field.category_id = :category
               AND above.position IS NOT NULL
               AND field.position IN (this.position, above.position)
            """)
        .param("id", id)
        .param("category", category)
        .update();
  }

  public void delete(UUID id) {
    database.sql("DELETE FROM catalog.spec_fields WHERE id = :id").param("id", id).update();
  }

  private static StatementSpec with(SpecField.Content content, StatementSpec statement) {
    return statement
        .param("label", content.label())
        .param("group", content.group())
        .param("unit", content.unit())
        .param("choices", content.choices().toArray(String[]::new))
        .param("filterable", content.filterable())
        .param("comparable", content.comparable())
        .param("variant", content.variant());
  }

  private static SpecField specField(ResultSet row, int number) throws SQLException {
    return new SpecField(
        row.getObject("id", UUID.class),
        row.getString("key"),
        SpecField.Kind.valueOf(row.getString("kind")),
        row.getLong("version"),
        new SpecField.Content(
            row.getString("label"),
            row.getString("group_name"),
            row.getString("unit"),
            List.of((String[]) row.getArray("choices").getArray()),
            row.getBoolean("filterable"),
            row.getBoolean("comparable"),
            row.getBoolean("is_variant")));
  }
}
