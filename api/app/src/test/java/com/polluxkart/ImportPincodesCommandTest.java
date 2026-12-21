package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.inventory.api.DirectoryImport;
import com.polluxkart.inventory.api.DirectoryImport.Column;
import com.polluxkart.inventory.api.DirectoryImport.Problem;
import com.polluxkart.inventory.api.DirectoryImport.Refusal;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

/** The program run as {@code java -jar app.jar import-pincodes <file>}, as somebody does on the server. */
@ExtendWith(OutputCaptureExtension.class)
class ImportPincodesCommandTest {

  /** The made-up file of the local shop and of the browser tests. */
  private static final Path SAMPLE = Path.of("../../infra/compose/sample-pincodes.csv");

  private static final JsonMapper JSON = new JsonMapper();

  private static String url;
  private static JdbcTemplate database;

  @BeforeAll
  static void aShopOfItsOwn() {
    url = TestDatabase.createEmpty();
    new Migrations().run(url, TestDatabase.MIGRATOR_PASSWORD);
    database =
        new JdbcTemplate(new DriverManagerDataSource(url, "pk_app", TestDatabase.APP_PASSWORD));
  }

  @Test
  void theSampleComesInOnceAndTheSecondRunSaysThatNothingChanged(CapturedOutput output) {
    run(SAMPLE.toString());

    assertThat(messagesIn(output.getOut()))
        .containsSubsequence(
            "Read 12 rows of 10 pincodes from the file.",
            "Added 10 pincodes, changed 0, and 0 were in the shop already as the file says.",
            "10 pincodes are in the shop now.",
            "Of them, 1 pincode has no point, so no circle covers it. Add it to an area by its pincode.");
    assertThat(
            database.queryForList(
                "SELECT pincode || ' ' || coalesce(latitude || ', ' || longitude, 'no point') FROM inventory.pincodes WHERE pincode IN ('999001', '999003', '999042') ORDER BY pincode",
                String.class))
        .as("the median of its post offices, without the one that has none")
        .containsExactly("999001 26.820000, 80.920000", "999003 27.100000, 81.200000", "999042 no point");
    assertThat(database.queryForList("SELECT pincode || ' ' || district || ' ' || state FROM inventory.pincodes ORDER BY pincode", String.class))
        .containsExactly(
            "999001 Sample North UTTAR_PRADESH",
            "999002 Sample North UTTAR_PRADESH",
            "999003 Sample South UTTAR_PRADESH",
            "999011 Sample Hills LADAKH",
            "999012 Sample Hills LADAKH",
            "999021 Sample Coast GOA",
            "999022 Sample Coast GOA",
            "999031 Sample Island ANDAMAN_AND_NICOBAR_ISLANDS",
            "999041 Sample Valley JAMMU_AND_KASHMIR",
            "999042 Sample Valley JAMMU_AND_KASHMIR");
    int before = output.getOut().length();

    run(SAMPLE.toString());

    assertThat(messagesIn(output.getOut().substring(before)))
        .containsSubsequence(
            "Read 12 rows of 10 pincodes from the file.",
            "Nothing has changed: all 10 pincodes were in the shop already as the file says.",
            "10 pincodes are in the shop now.");
    assertThat(database.queryForObject(
            "SELECT count(*) FROM audit.audit_log WHERE action = 'PINCODES_IMPORTED' AND actor = 'OPERATOR'",
            Integer.class))
        .as("only the first run changed something")
        .isOne();
  }

  @Test
  void aFileWithoutTheColumnsChangesNothingAndSaysWhichIsMissing(@TempDir Path folder) throws IOException {
    Path file = Files.writeString(folder.resolve("offices.csv"), "officename,pincode,statename\nSample,888001,GOA\n");

    assertThatThrownBy(() -> run(file.toString()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage(
            "Nothing was read, and nothing has changed: the first line of the file names no column for the"
                + " district, named district or districtname.");
    assertThat(database.queryForObject(
            "SELECT count(*) FROM inventory.pincodes WHERE pincode = '888001'", Integer.class))
        .isZero();
  }

  @Test
  void aFileThatIsNotThereChangesNothing() {
    assertThatThrownBy(() -> run("/nowhere/pincodes.csv"))
        .isInstanceOf(UncheckedIOException.class)
        .hasMessage("The file /nowhere/pincodes.csv cannot be read as text in UTF-8, so nothing has changed.");
  }

  @Test
  void theReportOfABigImportWithRefusedRows() {
    var report =
        new DirectoryImport(
            null,
            165_627,
            19_312,
            19_300,
            1,
            0,
            5,
            19_306,
            0,
            List.of(
                new Refusal(4_512, Problem.NOT_A_PINCODE, "0123"),
                new Refusal(8_890, Problem.UNKNOWN_STATE, "XYZ"),
                new Refusal(9_001, Problem.NO_DISTRICT, "226001"),
                new Refusal(9_002, Problem.DISTRICT_TOO_LONG, "A".repeat(40)),
                new Refusal(9_003, Problem.TOO_FEW_FIELDS, "3 fields"),
                new Refusal(12_345, Problem.STATES_DISAGREE, "194101")),
            30);

    assertThat(ImportPincodesCommand.describe(report))
        .isEqualTo(
            """
            Read 1,65,627 rows of 19,312 pincodes from the file.
            Added 19,300 pincodes, changed 1, and 0 were in the shop already as the file says.
            Refused 30 rows. The first of them:
              line 4,512: "0123" is no pincode
              line 8,890: the state "XYZ" is not one we know
              line 9,001: the pincode 226001 has no district
              line 9,002: the district "%s..." is too long
              line 9,003: the row ends too early, with 3 fields
              line 12,345: the pincode 194101 is in two states, so none of its rows came in
            5 pincodes of the shop are not in this file, and stay as they are.
            19,306 pincodes are in the shop now."""
                .formatted("A".repeat(40)));
  }

  @Test
  void theReportOfOneOfEach() {
    var report =
        new DirectoryImport(
            null, 1, 1, 0, 0, 1, 1, 2, 1, List.of(new Refusal(2, Problem.NOT_A_PINCODE, "1")), 1);

    assertThat(ImportPincodesCommand.describe(report))
        .isEqualTo(
            """
            Read 1 row of 1 pincode from the file.
            Nothing has changed: the 1 pincode was in the shop already as the file says.
            Refused 1 row. They are:
              line 2: "1" is no pincode
            1 pincode of the shop is not in this file, and stays as it is.
            2 pincodes are in the shop now.
            Of them, 1 pincode has no point, so no circle covers it. Add it to an area by its pincode.""");
  }

  @Test
  void theReportCountsThePincodesWithoutAPoint() {
    var report = new DirectoryImport(null, 2, 2, 2, 0, 0, 0, 1_20_000, 12_345, List.of(), 0);

    assertThat(ImportPincodesCommand.describe(report))
        .endsWith(
            """
            1,20,000 pincodes are in the shop now.
            Of them, 12,345 have no point, so no circle covers them. Add them to an area by their pincodes.""");
  }

  @Test
  void eachMissingColumnIsNamed() {
    assertThat(ImportPincodesCommand.describe(DirectoryImport.without(Column.PINCODE, 0, 0)))
        .endsWith("no column for the pincode, named pincode.");
    assertThat(ImportPincodesCommand.describe(DirectoryImport.without(Column.STATE, 0, 0)))
        .endsWith("no column for the state, named statename or state.");
  }

  /** No web address brings pincodes in. */
  @Test
  void nothingElseImportsTheDirectory() {
    var callers =
        new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("com.polluxkart").stream()
                .flatMap(type -> type.getMethods().stream())
                .filter(method -> method.getName().equals("importDirectory"))
                .flatMap(method -> method.getAccessesToSelf().stream())
                .map(access -> access.getOriginOwner().getSimpleName());

    assertThat(callers).containsOnly("ImportPincodesCommand");
  }

  /** What the lines of the log say. Each is a JSON object. */
  private static List<String> messagesIn(String log) {
    return log.lines()
        .filter(line -> line.startsWith("{"))
        .map(line -> JSON.readTree(line).path("message").asString())
        .toList();
  }

  private static void run(String file) {
    PolluxKartApplication.main(
        new String[] {"import-pincodes", file, "--polluxkart.database.url=" + url});
  }
}
