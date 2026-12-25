package com.polluxkart;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/**
 * Whoever owns the tables, which the migrations made. For a test of a rule that stands behind the rights of
 * the shop, such as a trigger that a login with more rights would still meet.
 */
public final class TableOwner {

  private TableOwner() {}

  /**
   * Runs one statement in a transaction that is rolled back, so nothing it does stays.
   *
   * @return the message of the database's refusal, or an empty text when it worked
   */
  public static String tries(String sql) {
    try (Connection owner = connect()) {
      owner.setAutoCommit(false);
      try (var statement = owner.createStatement()) {
        statement.execute(sql);
        return "";
      } catch (SQLException refused) {
        return refused.getMessage();
      } finally {
        owner.rollback();
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Runs one statement that stays, for a state that the shop itself reaches only after years. */
  public static void does(String sql) {
    try (Connection owner = connect(); var statement = owner.createStatement()) {
      statement.execute(sql);
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Connection connect() throws SQLException {
    var login = new Properties();
    login.setProperty("user", "pk_migrator");
    login.setProperty("password", TestDatabase.MIGRATOR_PASSWORD);
    return DriverManager.getConnection(TestDatabase.shared(), login);
  }
}
