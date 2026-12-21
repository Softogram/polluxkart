package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.IntegrationTest;
import com.polluxkart.inventory.api.DirectoryImport;
import com.polluxkart.inventory.api.DirectoryImport.Column;
import com.polluxkart.inventory.api.DirectoryImport.Problem;
import com.polluxkart.inventory.api.DirectoryImport.Refusal;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The import of the India Post directory, over a real database with the rights of the running shop, as the
 * command {@code import-pincodes} does it. The shop may not delete pincodes, so each test takes pincodes of
 * its own, and counts what the others left around it.
 */
@IntegrationTest
class PincodeImportTest {

  private static final String NAMES = "officename,pincode,officetype,district,statename\n";
  private static final String POINTS = "officename,pincode,officetype,district,statename,latitude,longitude\n";

  /** Pincodes that no other test uses: 700000 and up, a hundred for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(700_000);

  @Autowired private PincodeDirectoryApi directory;
  @Autowired private JdbcTemplate database;

  private int first;

  @BeforeEach
  void pincodesOfItsOwn() {
    first = NEXT.getAndAdd(100);
  }

  @Test
  void aNewFileComesIn() {
    int before = inShop();
    int withoutPoint = withoutPoint();

    DirectoryImport report =
        directory.importDirectory(
            NAMES
                + row("Sample Nagar S.O", 0, "SAMPLE NORTH", "UTTAR PRADESH")
                + row("Sample Bagh B.O", 0, "SAMPLE NORTH", "UTTAR PRADESH")
                + row("Sample Beach S.O", 1, "SAMPLE COAST", "GOA"));

    assertThat(report)
        .isEqualTo(
            new DirectoryImport(null, 3, 2, 2, 0, 0, before, before + 2, withoutPoint + 2, List.of(), 0));
    assertThat(placeOf(0)).isEqualTo("Sample North UTTAR_PRADESH");
    assertThat(placeOf(1)).isEqualTo("Sample Coast GOA");
  }

  /** The second run writes no row at all, which PostgreSQL's own row version (xmin) shows. */
  @Test
  void theSameFileTwiceChangesNothingTheSecondTime() {
    String file = fileOf(40);
    directory.importDirectory(file);
    String versions = rowVersions();
    long entries = importEntries();
    int before = inShop();

    DirectoryImport again = directory.importDirectory(file);

    assertThat(again)
        .isEqualTo(
            new DirectoryImport(null, 40, 40, 0, 0, 40, before - 40, before, withoutPoint(), List.of(), 0));
    assertThat(again.changedAnything()).isFalse();
    assertThat(rowVersions()).as("no row was written").isEqualTo(versions);
    assertThat(importEntries()).as("and nothing goes into the audit log").isEqualTo(entries);
  }

  @Test
  void aChangedFileChangesOnlyWhatChanged() {
    directory.importDirectory(fileOf(5));
    String untouched = rowVersionOf(1);
    int before = inShop();

    DirectoryImport report =
        directory.importDirectory(
            NAMES
                + row("Sample", 0, "SAMPLE MOVED", "GOA")
                + row("Sample", 1, "SAMPLE 1", "GOA")
                + row("Sample", 2, "SAMPLE 2", "LADAKH")
                + row("Sample", 3, "SAMPLE 3", "GOA")
                + row("Sample", 4, "SAMPLE 4", "GOA")
                + row("Sample", 5, "SAMPLE NEW", "GOA"));

    assertThat(report.added()).isEqualTo(1);
    assertThat(report.changed()).as("a new district and a new state").isEqualTo(2);
    assertThat(report.unchanged()).isEqualTo(3);
    assertThat(report.notInFile()).as("what the other tests left").isEqualTo(before - 5);
    assertThat(report.inShop()).isEqualTo(before + 1);
    assertThat(placeOf(0)).isEqualTo("Sample Moved GOA");
    assertThat(placeOf(2)).isEqualTo("Sample 2 LADAKH");
    assertThat(placeOf(5)).isEqualTo("Sample New GOA");
    assertThat(rowVersionOf(1)).as("a neighbour that stayed the same").isEqualTo(untouched);
  }

  /** India Post rarely takes a pincode away, and a file of one state must not empty the others. */
  @Test
  void aPincodeThatTheFileDoesNotHaveStays() {
    directory.importDirectory(fileOf(3));
    int before = inShop();

    DirectoryImport report = directory.importDirectory(NAMES + row("Sample", 0, "SAMPLE 0", "GOA"));

    assertThat(report.unchanged()).isEqualTo(1);
    assertThat(report.notInFile()).isEqualTo(before - 1);
    assertThat(report.inShop()).isEqualTo(before);
    assertThat(placeOf(2)).isEqualTo("Sample 2 GOA");
  }

  @Test
  void badRowsAreReportedAndTheGoodOnesStillComeIn() {
    DirectoryImport report =
        directory.importDirectory(
            NAMES
                + "Sample,099999,PO,SAMPLE,GOA\n"
                + row("Sample", 2, "SAMPLE TWO", "GOA")
                + row("Sample", 3, "SAMPLE", "ATLANTIS")
                + row("Sample", 4, "", "GOA")
                + row("Sample", 5, "SAMPLE FIVE", "GOA"));

    assertThat(report.added()).isEqualTo(2);
    assertThat(report.refusedCount()).isEqualTo(3);
    assertThat(report.refused())
        .containsExactly(
            new Refusal(2, Problem.NOT_A_PINCODE, "099999"),
            new Refusal(4, Problem.UNKNOWN_STATE, "ATLANTIS"),
            new Refusal(5, Problem.NO_DISTRICT, pincode(4)));
    assertThat(placeOf(2)).isEqualTo("Sample Two GOA");
    assertThat(placeOf(3)).isNull();
    assertThat(placeOf(4)).isNull();
  }

  @Test
  void aReportNamesTheFirstTwentyRefusalsAndCountsThemAll() {
    String bad =
        IntStream.range(0, 25).mapToObj(i -> row("Sample", i, "SAMPLE", "ATLANTIS")).collect(Collectors.joining());

    DirectoryImport report = directory.importDirectory(NAMES + bad + row("Sample", 30, "SAMPLE", "GOA"));

    assertThat(report.refusedCount()).isEqualTo(25);
    assertThat(report.refused()).hasSize(20);
    assertThat(report.refused().getFirst().line()).isEqualTo(2);
    assertThat(report.refused().getLast().line()).isEqualTo(21);
    assertThat(report.added()).isEqualTo(1);
  }

  @Test
  void aFileWithoutAStateChangesNothing() {
    int before = inShop();

    DirectoryImport report = directory.importDirectory("officename,pincode,district\nSample," + pincode(0) + ",SAMPLE\n");

    assertThat(report).isEqualTo(DirectoryImport.without(Column.STATE, before, withoutPoint()));
    assertThat(placeOf(0)).isNull();
  }

  @Test
  void anImportThatChangesSomethingIsInTheAuditLog() {
    directory.importDirectory(fileOf(2));
    int before = inShop();

    directory.importDirectory(
        NAMES
            + row("Sample", 0, "SAMPLE MOVED", "GOA")
            + row("Sample", 1, "SAMPLE 1", "GOA")
            + row("Sample", 2, "SAMPLE NEW", "GOA"));

    auditLogHas("OPERATOR PINCODES %d->%d, PINCODES_CHANGED null->1".formatted(before, before + 1));
  }

  /** The point of a pincode is the median of its post offices, so one far-off office cannot move it. */
  @Test
  void eachPincodeGetsTheMedianPointOfItsPostOffices() {
    int withoutPoint = withoutPoint();

    DirectoryImport report =
        directory.importDirectory(
            POINTS
                + pointRow(0, "SAMPLE", "GOA", "15.100000", "73.900000")
                + pointRow(0, "SAMPLE", "GOA", "15.200000", "74.000000")
                + pointRow(0, "SAMPLE", "GOA", "19.000000", "74.100000")
                + pointRow(1, "SAMPLE", "GOA", "NA", "NA")
                + pointRow(2, "SAMPLE", "GOA", "15.300000", "74.200000")
                + pointRow(2, "SAMPLE", "GOA", "15.400000", "74.300000"));

    assertThat(pointOf(0)).isEqualTo("15.200000 74.000000");
    assertThat(pointOf(1)).isNull();
    assertThat(pointOf(2)).as("two in the middle are averaged").isEqualTo("15.350000 74.250000");
    assertThat(report.withoutPoint()).isEqualTo(withoutPoint + 1);
  }

  @Test
  void theSameFileWithPointsTwiceChangesNothing() {
    String file = POINTS + pointRow(0, "SAMPLE", "GOA", "15.1", "73.9") + pointRow(1, "SAMPLE", "GOA", "15.2", "74");
    directory.importDirectory(file);
    String versions = rowVersions();

    DirectoryImport again = directory.importDirectory(file);

    assertThat(again.changedAnything()).isFalse();
    assertThat(again.unchanged()).isEqualTo(2);
    assertThat(rowVersions()).as("no row was written").isEqualTo(versions);
  }

  /** A point that moved is a change, as a district that moved is. */
  @Test
  void aPointThatMovedCountsAsAChange() {
    directory.importDirectory(
        POINTS + pointRow(0, "SAMPLE", "GOA", "15.1", "73.9") + pointRow(1, "SAMPLE", "GOA", "15.2", "74"));
    String untouched = rowVersionOf(1);

    DirectoryImport report =
        directory.importDirectory(
            POINTS + pointRow(0, "SAMPLE", "GOA", "15.15", "73.9") + pointRow(1, "SAMPLE", "GOA", "15.2", "74"));

    assertThat(report.changed()).isEqualTo(1);
    assertThat(report.unchanged()).isEqualTo(1);
    assertThat(pointOf(0)).isEqualTo("15.150000 73.900000");
    assertThat(rowVersionOf(1)).as("a neighbour that stayed the same").isEqualTo(untouched);
  }

  /** A file that has no point for a pincode, or no points at all, takes away no point that the shop has. */
  @Test
  void aFileWithoutAPointKeepsThePointOfTheShop() {
    directory.importDirectory(
        POINTS + pointRow(0, "SAMPLE", "GOA", "15.1", "73.9") + pointRow(1, "SAMPLE", "GOA", "15.2", "74"));
    String versions = rowVersions();

    DirectoryImport withNa =
        directory.importDirectory(
            POINTS + pointRow(0, "SAMPLE", "GOA", "NA", "NA") + pointRow(1, "SAMPLE", "GOA", "", ""));
    DirectoryImport withoutColumns =
        directory.importDirectory(NAMES + row("Sample", 0, "SAMPLE", "GOA") + row("Sample", 1, "SAMPLE", "GOA"));

    assertThat(withNa.changedAnything()).isFalse();
    assertThat(withoutColumns.changedAnything()).isFalse();
    assertThat(pointOf(0)).isEqualTo("15.100000 73.900000");
    assertThat(pointOf(1)).isEqualTo("15.200000 74.000000");
    assertThat(rowVersions()).as("no row was written").isEqualTo(versions);
  }

  /** But a pincode that moves to another district keeps its point when the file has none for it. */
  @Test
  void aPincodeThatMovesKeepsItsPointWhenTheFileHasNone() {
    directory.importDirectory(POINTS + pointRow(0, "SAMPLE", "GOA", "15.1", "73.9"));

    DirectoryImport report = directory.importDirectory(POINTS + pointRow(0, "SAMPLE MOVED", "GOA", "NA", "NA"));

    assertThat(report.changed()).isEqualTo(1);
    assertThat(placeOf(0)).isEqualTo("Sample Moved GOA");
    assertThat(pointOf(0)).isEqualTo("15.100000 73.900000");
  }

  /** Our own rule comes first, but the database refuses a point outside India, or half a point. */
  @Test
  void theDatabaseRefusesAPointThatCannotBe() {
    directory.importDirectory(POINTS + pointRow(0, "SAMPLE", "GOA", "15.1", "73.9"));
    for (String change :
        List.of(
            "latitude = 5.999999",
            "latitude = 38.000001",
            "longitude = 67.999999",
            "longitude = 98.000001",
            "latitude = NULL",
            "longitude = NULL")) {
      assertThatThrownBy(
              () -> database.update("UPDATE inventory.pincodes SET " + change + " WHERE pincode = ?", pincode(0)))
          .as(change)
          .isInstanceOf(DataAccessException.class);
    }
    assertThat(pointOf(0)).isEqualTo("15.100000 73.900000");
  }

  /** The second waits for the first, then finds nothing left to do. */
  @Test
  void twoImportsAtOnceAddEachPincodeOnce() throws Exception {
    String file = fileOf(60);
    var ready = new CountDownLatch(1);
    Callable<DirectoryImport> run =
        () -> {
          ready.await();
          return directory.importDirectory(file);
        };
    List<DirectoryImport> reports;
    try (var threads = Executors.newFixedThreadPool(2)) {
      List<Future<DirectoryImport>> both = List.of(threads.submit(run), threads.submit(run));
      ready.countDown();
      reports = List.of(both.get(0).get(), both.get(1).get());
    }

    assertThat(reports).extracting(DirectoryImport::added).containsExactlyInAnyOrder(60, 0);
    assertThat(reports).extracting(DirectoryImport::unchanged).containsExactlyInAnyOrder(0, 60);
    assertThat(placeOf(59)).isEqualTo("Sample 59 GOA");
  }

  /** The import never deletes, so the shop may not either. */
  @Test
  void theShopMayAddAndChangePincodesButNeverDeleteOne() {
    String rights =
        """
        SELECT string_agg(right_name, ' ' ORDER BY right_name)
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege('inventory.pincodes', right_name)
        """;

    assertThat(database.queryForObject(rights, String.class)).isEqualTo("INSERT SELECT UPDATE");
    assertThatThrownBy(() -> database.update("DELETE FROM inventory.pincodes WHERE pincode = '999999'"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  /** Our own rules come first, but the database refuses the same, whatever the code does. */
  @Test
  void theDatabaseRefusesWhatIsNoPincode() {
    for (String row :
        List.of(
            "('099999', 'Sample', 'GOA')",
            "('99999', 'Sample', 'GOA')",
            "('99999a', 'Sample', 'GOA')",
            "('" + pincode(0) + "', '', 'GOA')",
            "('" + pincode(0) + "', '" + "A".repeat(81) + "', 'GOA')",
            "('" + pincode(0) + "', 'Sample', 'ATLANTIS')")) {
      assertThatThrownBy(
              () ->
                  database.update(
                      "INSERT INTO inventory.pincodes (pincode, district, state) VALUES " + row))
          .as(row)
          .isInstanceOf(DataAccessException.class);
    }
  }

  private String pincode(int number) {
    return String.valueOf(first + number);
  }

  private String row(String office, int number, String district, String state) {
    return "\"%s\",%s,PO,%s,%s\n".formatted(office, pincode(number), district, state);
  }

  private String pointRow(int number, String district, String state, String latitude, String longitude) {
    return "Sample,%s,PO,%s,%s,%s,%s\n".formatted(pincode(number), district, state, latitude, longitude);
  }

  /** Its latitude and longitude, or null without a point. */
  private String pointOf(int number) {
    return database.queryForObject(
        "SELECT latitude || ' ' || longitude FROM inventory.pincodes WHERE pincode = ?", String.class, pincode(number));
  }

  private int withoutPoint() {
    return database.queryForObject("SELECT count(*) FROM inventory.pincodes WHERE latitude IS NULL", Integer.class);
  }

  /** A file of this many pincodes in Goa, each in a district of its own. */
  private String fileOf(int pincodes) {
    return NAMES
        + IntStream.range(0, pincodes)
            .mapToObj(number -> row("Sample", number, "SAMPLE " + number, "GOA"))
            .collect(Collectors.joining());
  }

  private String placeOf(int number) {
    List<String> found =
        database.queryForList(
            "SELECT district || ' ' || state FROM inventory.pincodes WHERE pincode = ?",
            String.class,
            pincode(number));
    return found.isEmpty() ? null : found.getFirst();
  }

  private int inShop() {
    return database.queryForObject("SELECT count(*) FROM inventory.pincodes", Integer.class);
  }

  private String rowVersions() {
    return database.queryForObject(
        "SELECT string_agg(xmin::text, ',' ORDER BY pincode) FROM inventory.pincodes", String.class);
  }

  private String rowVersionOf(int number) {
    return database.queryForObject(
        "SELECT xmin::text FROM inventory.pincodes WHERE pincode = ?", String.class, pincode(number));
  }

  /**
   * The audit entries of imports, counted where they are kept in the transaction of the import, so nothing
   * has to wait for an entry that must not come.
   */
  private long importEntries() {
    return database.queryForObject(
        """
        SELECT count(*) FROM platform.event_publication
         WHERE listener_id = 'audit.write' AND serialized_event::jsonb ->> 'action' = 'PINCODES_IMPORTED'
        """,
        Long.class);
  }

  /** Waits until the audit log has this entry of an import, by the operator and about no one thing. */
  private void auditLogHas(String expected) {
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(
            () ->
                assertThat(
                        database.queryForList(
                            """
                            SELECT actor || ' ' || (
                                     SELECT string_agg(
                                              format('%s %s->%s', change ->> 'field',
                                                     coalesce(change ->> 'before', 'null'),
                                                     coalesce(change ->> 'after', 'null')),
                                              ', ' ORDER BY change ->> 'field')
                                       FROM jsonb_array_elements(changes) change)
                              FROM audit.audit_log
                             WHERE action = 'PINCODES_IMPORTED' AND subject IS NULL AND actor_id IS NULL
                            """,
                            String.class))
                    .contains(expected));
  }
}
