package boundaryfixtures.bad.alpha.internal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Breaks the rule on purpose: nobody closes the streams, so their connections stay taken. */
class KeepsAConnection {

  long first(JdbcClient database) {
    return database.sql("SELECT 1").query(Integer.class).stream().count();
  }

  long second(JdbcTemplate database) {
    return database.queryForStream("SELECT 1", (row, number) -> row.getInt(1)).count();
  }
}
