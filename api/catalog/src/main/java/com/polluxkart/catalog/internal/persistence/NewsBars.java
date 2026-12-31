package com.polluxkart.catalog.internal.persistence;

import com.polluxkart.catalog.internal.NewsBar;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The one bar with news, kept in a table of one row. */
@Repository
public class NewsBars {

  private static final String READ = "SELECT sentence, version FROM catalog.news_bar";

  private final JdbcClient database;

  NewsBars(JdbcClient database) {
    this.database = database;
  }

  public NewsBar read() {
    return database.sql(READ).query(NewsBars::bar).single();
  }

  /** And holds it until the transaction ends, so that a second admin waits. */
  public NewsBar hold() {
    return database.sql(READ + " FOR UPDATE").query(NewsBars::bar).single();
  }

  /** @param sentence null takes the bar away */
  public void change(@Nullable String sentence) {
    database
        .sql("UPDATE catalog.news_bar SET sentence = :sentence, version = version + 1")
        .param("sentence", sentence)
        .update();
  }

  private static NewsBar bar(ResultSet row, int number) throws SQLException {
    return new NewsBar(row.getString("sentence"), row.getLong("version"));
  }
}
