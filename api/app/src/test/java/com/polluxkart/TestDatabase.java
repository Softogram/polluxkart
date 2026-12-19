package com.polluxkart;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * A real PostgreSQL for the whole test run, started once. Its roles come from the same script the servers
 * use, so a missing right fails here and not on launch day.
 */
final class TestDatabase {

  static final String APP_PASSWORD = "made-up-app-password";
  static final String MIGRATOR_PASSWORD = "made-up-migrator-password";

  private static final String SCRIPT = "/create-roles.sql";
  private static final AtomicInteger NUMBER = new AtomicInteger();

  private static final PostgreSQLContainer SERVER =
      new PostgreSQLContainer("postgres:18")
          .withCopyFileToContainer(
              MountableFile.forHostPath(Path.of("../../ops/database/create-roles.sql")), SCRIPT)
          .withEnv(
              Map.of(
                  "POLLUXKART_DATABASE_APP_PASSWORD", APP_PASSWORD,
                  "POLLUXKART_DATABASE_MIGRATOR_PASSWORD", MIGRATOR_PASSWORD))
          // Spring keeps up to 32 started programs for later tests, and each holds 10 connections. No
          // fsync, which is Testcontainers' own choice: this data need not survive a power cut.
          .withCommand("postgres", "-c", "max_connections=400", "-c", "fsync=off");

  /** The database that tests share, with every migration applied. */
  private static final String SHARED;

  static {
    SERVER.start();
    SHARED = createEmpty();
    new Migrations().run(SHARED, MIGRATOR_PASSWORD);
  }

  private TestDatabase() {}

  static String shared() {
    return SHARED;
  }

  /** A new database with the two roles and nothing else, for a test that needs one to itself. */
  static String createEmpty() {
    String name = "test_" + NUMBER.incrementAndGet();
    try {
      var result =
          SERVER.execInContainer(
              "psql", "-U", SERVER.getUsername(), "-v", "database=" + name, "-f", SCRIPT);
      if (result.getExitCode() != 0) {
        throw new IllegalStateException(result.getStderr());
      }
    } catch (IOException e) {
      throw new IllegalStateException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
    return "jdbc:postgresql://%s:%d/%s"
        .formatted(SERVER.getHost(), SERVER.getFirstMappedPort(), name);
  }

  /** Points the program at the shared database. */
  static final class Connect
      implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
      TestPropertyValues.of("polluxkart.database.url=" + shared()).applyTo(context);
    }
  }
}
