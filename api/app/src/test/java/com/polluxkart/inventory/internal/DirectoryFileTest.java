package com.polluxkart.inventory.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.inventory.api.DirectoryImport.Column;
import com.polluxkart.inventory.api.DirectoryImport.Problem;
import com.polluxkart.inventory.api.DirectoryImport.Refusal;
import com.polluxkart.shared.IndianState;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** How a file of the India Post directory is read, without a database. */
class DirectoryFileTest {

  /** The layout of the directory on data.gov.in since 2020. */
  private static final String NEWER =
      "circlename,regionname,divisionname,officename,pincode,officetype,delivery,district,statename,latitude,longitude\n";

  /** The few columns that matter, and a point. */
  private static final String POINTS = "pincode,district,statename,latitude,longitude\n";

  /** The layout of the older copies that circulate. */
  private static final String OLDER =
      "officename,pincode,officeType,Deliverystatus,divisionname,regionname,circlename,Taluk,Districtname,statename\n";

  @Test
  void readsTheNewerLayout() {
    var read =
        DirectoryFile.read(
            NEWER
                + "C,R,D,Sample Nagar S.O,999001,PO,Delivery,SAMPLE NORTH,UTTAR PRADESH,NA,NA\n"
                + "C,R,D,Sample Beach S.O,999021,PO,Delivery,SAMPLE COAST,GOA,15.1,73.9\n");

    assertThat(read.missingColumn()).isNull();
    assertThat(read.rows()).isEqualTo(2);
    assertThat(read.places())
        .containsExactly(
            Map.entry("999001", new PincodePlace("Sample North", IndianState.UTTAR_PRADESH, null)),
            Map.entry("999021", new PincodePlace("Sample Coast", IndianState.GOA, point("15.1", "73.9"))));
    assertThat(read.refused()).isEmpty();
  }

  @Test
  void readsTheOlderLayoutWithOtherNamesInAnotherOrder() {
    var read =
        DirectoryFile.read(OLDER + "Sample Pass S.O,999011,S.O,Delivery,D,R,C,Sample,SAMPLE HILLS,Ladakh\n");

    assertThat(read.places())
        .containsExactly(Map.entry("999011", new PincodePlace("Sample Hills", IndianState.LADAKH, null)));
  }

  @Test
  void namesOfColumnsInAnyCaseAndWithSpaces() {
    var read = DirectoryFile.read(" STATE ,PinCode, District\nGoa,999021,North Goa\n");

    assertThat(read.places())
        .containsExactly(Map.entry("999021", new PincodePlace("North Goa", IndianState.GOA, null)));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          officename,district,statename        | PINCODE
          officename,pincode,district          | STATE
          officename,pincode,statename,taluk   | DISTRICT
          ''                                   | PINCODE
          """)
  void aFileWithoutAColumnThatMattersIsNotRead(String names, Column missing) {
    var read = DirectoryFile.read(names + "\nSample,999001,SAMPLE,GOA\n");

    assertThat(read.missingColumn()).isEqualTo(missing);
    assertThat(read.places()).isEmpty();
    assertThat(read.rows()).isZero();
  }

  @Test
  void anEmptyFileHasNoColumns() {
    assertThat(DirectoryFile.read("").missingColumn()).isEqualTo(Column.PINCODE);
  }

  /** Spreadsheets write a mark at the start, quote names with commas, and end lines with \r\n. */
  @Test
  void readsWhatSpreadsheetsWrite() {
    var read =
        DirectoryFile.read(
            "\uFEFFofficename,pincode,district,statename\r\n"
                + "\"Sample Ganj, Old Town B.O\",999002,\"SAMPLE \"\"NORTH\"\"\",UTTAR PRADESH\r\n"
                + "\"A name\nover two lines\",999003,SAMPLE SOUTH,UTTAR PRADESH\r\n"
                + "Sample,0999,SAMPLE,GOA\r\n");

    assertThat(read.places())
        .containsExactly(
            Map.entry("999002", new PincodePlace("Sample \"North\"", IndianState.UTTAR_PRADESH, null)),
            Map.entry("999003", new PincodePlace("Sample South", IndianState.UTTAR_PRADESH, null)));
    // The name over two lines moves the next row to line 5.
    assertThat(read.refused()).containsExactly(new Refusal(5, Problem.NOT_A_PINCODE, "0999"));
  }

  @Test
  void emptyLinesAreNoRows() {
    var read = DirectoryFile.read("pincode,district,state\n\n999021,SAMPLE COAST,GOA\n\n\n");

    assertThat(read.rows()).isEqualTo(1);
    assertThat(read.places()).containsOnlyKeys("999021");
  }

  /** The line of column names is line 1, so the first row is line 2. */
  @Test
  void badRowsAreRefusedWithTheirLineAndTheGoodOnesComeThrough() {
    String longName = "A".repeat(81);
    var read =
        DirectoryFile.read(
            "officename,pincode,district,statename\n"
                + "Sample,99900,SAMPLE,GOA\n"
                + "Sample,9990012,SAMPLE,GOA\n"
                + "Sample,099901,SAMPLE,GOA\n"
                + "Sample,99a901,SAMPLE,GOA\n"
                + "Sample,999021,SAMPLE COAST,GOA\n"
                + "Sample,999031,SAMPLE,ATLANTIS\n"
                + "Sample,999041,  ,GOA\n"
                + "Sample,999051\n"
                + "Sample,999061,"
                + longName
                + ",GOA\n"
                + "Sample, 999071 , SAMPLE BAY ,goa\n");

    assertThat(read.rows()).isEqualTo(10);
    assertThat(read.places())
        .containsExactly(
            Map.entry("999021", new PincodePlace("Sample Coast", IndianState.GOA, null)),
            Map.entry("999071", new PincodePlace("Sample Bay", IndianState.GOA, null)));
    assertThat(read.refused())
        .containsExactly(
            new Refusal(2, Problem.NOT_A_PINCODE, "99900"),
            new Refusal(3, Problem.NOT_A_PINCODE, "9990012"),
            new Refusal(4, Problem.NOT_A_PINCODE, "099901"),
            new Refusal(5, Problem.NOT_A_PINCODE, "99a901"),
            new Refusal(7, Problem.UNKNOWN_STATE, "ATLANTIS"),
            new Refusal(8, Problem.NO_DISTRICT, "999041"),
            new Refusal(9, Problem.TOO_FEW_FIELDS, "2 fields"),
            new Refusal(10, Problem.DISTRICT_TOO_LONG, "A".repeat(40)));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          UTTAR PRADESH                                 | UTTAR_PRADESH
          Uttar Pradesh                                 | UTTAR_PRADESH
          JAMMU & KASHMIR                               | JAMMU_AND_KASHMIR
          Jammu and Kashmir                             | JAMMU_AND_KASHMIR
          THE DADRA AND NAGAR HAVELI AND DAMAN AND DIU  | DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU
          Dadra & Nagar Haveli                          | DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU
          DAMAN & DIU                                   | DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU
          ANDAMAN & NICOBAR ISLANDS                     | ANDAMAN_AND_NICOBAR_ISLANDS
          Andaman and Nicobar                           | ANDAMAN_AND_NICOBAR_ISLANDS
          Orissa                                        | ODISHA
          Pondicherry                                   | PUDUCHERRY
          Uttaranchal                                   | UTTARAKHAND
          Chattisgarh                                   | CHHATTISGARH
          NCT of Delhi                                  | DELHI
          DELHI                                         | DELHI
          Telangana                                     | TELANGANA
          LADAKH                                        | LADAKH
          """)
  void statesAsTheDirectoryWritesThem(String written, IndianState state) {
    assertThat(StateNames.of(written)).contains(state);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "  ", "UTTAR", "PRADESH", "BOMBAY", "UTTAR PRADESH EAST", "THE"})
  void otherNamesAreNoState(String written) {
    assertThat(StateNames.of(written)).isEmpty();
  }

  @Test
  void everyStateHasItsOwnName() {
    for (IndianState state : IndianState.values()) {
      assertThat(StateNames.of(state.name().replace('_', ' '))).contains(state);
    }
  }

  /** The tax depends on the state, so a guess could cost money. */
  @Test
  void aPincodeInTwoStatesIsRefusedAtTheFirstRowThatDisagrees() {
    var read =
        DirectoryFile.read(
            "pincode,district,statename\n"
                + "999001,SAMPLE NORTH,UTTAR PRADESH\n"
                + "999021,SAMPLE COAST,GOA\n"
                + "999001,SAMPLE NORTH,UTTAR PRADESH\n"
                + "999001,SAMPLE EAST,BIHAR\n"
                + "999001,SAMPLE WEST,GOA\n"
                + "99999,SAMPLE,GOA\n");

    assertThat(read.places()).containsOnlyKeys("999021");
    assertThat(read.refused())
        .as("in the order of the file")
        .containsExactly(
            new Refusal(5, Problem.STATES_DISAGREE, "999001"),
            new Refusal(7, Problem.NOT_A_PINCODE, "99999"));
  }

  @Test
  void theDistrictOfMostRowsWins() {
    var read =
        DirectoryFile.read(
            "pincode,district,statename\n"
                + "999001,SAMPLE WEST,GOA\n"
                + "999001,SAMPLE NORTH,GOA\n"
                + "999001,SAMPLE WEST,GOA\n");

    assertThat(read.places().get("999001").district())
        .as("also when another comes first in the alphabet")
        .isEqualTo("Sample West");
  }

  /** So a file whose rows came in another order changes nothing. */
  @Test
  void theOrderOfTheRowsChangesNothing() {
    List<String> rows =
        new ArrayList<>(
            List.of(
                "999001,SAMPLE WEST,GOA",
                "999001,SAMPLE NORTH,GOA",
                "999002,SAMPLE EAST,GOA",
                "999002,SAMPLE EAST,GOA",
                "999002,SAMPLE AND MORE,GOA",
                "999003,SAMPLE SOUTH,LADAKH"));
    var first = DirectoryFile.read("pincode,district,statename\n" + String.join("\n", rows));
    for (int turn = 0; turn < 20; turn++) {
      Collections.shuffle(rows);
      var shuffled = DirectoryFile.read("pincode,district,statename\n" + String.join("\n", rows));
      assertThat(shuffled.places()).isEqualTo(first.places());
    }
    // On a tie, the first in the alphabet.
    assertThat(first.places().get("999001").district()).isEqualTo("Sample North");
    assertThat(first.places().get("999002").district()).isEqualTo("Sample East");
  }

  /** The median, so that one post office far away does not move its pincode. */
  @Test
  void aPincodeGetsTheMedianOfThePointsOfItsPostOffices() {
    var read =
        DirectoryFile.read(
            POINTS
                + "999001,SAMPLE,GOA,15.1,73.9\n"
                + "999001,SAMPLE,GOA,15.2,74.2\n"
                + "999001,SAMPLE,GOA,22.0,74.0\n");

    assertThat(read.places().get("999001").point()).isEqualTo(point("15.2", "74.0"));
  }

  /** With an even number, the two in the middle are averaged, and the average keeps six decimals. */
  @Test
  void theTwoInTheMiddleAreAveraged() {
    var read =
        DirectoryFile.read(
            POINTS
                + "999001,SAMPLE,GOA,15.1,73.9\n"
                + "999001,SAMPLE,GOA,15.4,74.3\n"
                + "999001,SAMPLE,GOA,15.2,74.1\n"
                + "999001,SAMPLE,GOA,15.3,74.2\n"
                + "999002,SAMPLE,GOA,15.000001,74.000001\n"
                + "999002,SAMPLE,GOA,15.000002,74.000004\n"
                + "999003,SAMPLE,GOA,15.0000004,74.0000005\n");

    assertThat(read.places().get("999001").point()).isEqualTo(point("15.25", "74.15"));
    assertThat(read.places().get("999002").point())
        .as("half a millionth rounds up")
        .isEqualTo(point("15.000002", "74.000003"));
    assertThat(read.places().get("999003").point())
        .as("seven decimals are rounded to six")
        .isEqualTo(point("15", "74.000001"));
  }

  /** Such a row still counts for its district and its state. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "NA,NA",
        ",",
        "north,east",
        "15.6.1,74",
        "15.1,",
        ",74",
        "-15.1,74",
        "5.999999,74",
        "38.000001,74",
        "15.1,67.999999",
        "15.1,98.000001",
        "1e1,74",
        "15.1 N,74"
      })
  void aPointThatCannotBeIsLeftOut(String point) {
    var read =
        DirectoryFile.read(
            POINTS
                + "999001,SAMPLE WEST,GOA,"
                + point
                + "\n999001,SAMPLE WEST,GOA,NA,NA\n999001,SAMPLE EAST,GOA,15.5,74.5\n");

    assertThat(read.places().get("999001"))
        .isEqualTo(new PincodePlace("Sample West", IndianState.GOA, point("15.5", "74.5")));
    assertThat(read.refused()).isEmpty();
  }

  @Test
  void theEdgesOfIndiaAreInside() {
    var read =
        DirectoryFile.read(
            POINTS + "999001,SAMPLE,GOA,6,68\n999002,SAMPLE,GOA,38.000000,98\n999003,SAMPLE,GOA, 15.5 , 74.5 \n");

    assertThat(read.places().get("999001").point()).isEqualTo(point("6", "68"));
    assertThat(read.places().get("999002").point()).isEqualTo(point("38", "98"));
    assertThat(read.places().get("999003").point()).isEqualTo(point("15.5", "74.5"));
  }

  @Test
  void aPincodeWithoutAnyPointHasNone() {
    var read = DirectoryFile.read(POINTS + "999001,SAMPLE,GOA,NA,NA\n999001,SAMPLE,GOA,,\n");

    assertThat(read.places().get("999001")).isEqualTo(new PincodePlace("Sample", IndianState.GOA, null));
  }

  /** An older copy of the directory, or a file without one of the two columns. */
  @ParameterizedTest
  @ValueSource(strings = {"pincode,district,statename", "pincode,district,statename,latitude"})
  void aFileWithoutPointsGivesNoPincodeAPoint(String names) {
    var read = DirectoryFile.read(names + "\n999001,SAMPLE,GOA,15.1,73.9\n");

    assertThat(read.places().get("999001")).isEqualTo(new PincodePlace("Sample", IndianState.GOA, null));
  }

  @Test
  void theColumnsOfThePointInAnyCase() {
    var read = DirectoryFile.read("pincode,district,statename, Latitude , LONGITUDE \n999001,SAMPLE,GOA,15.1,73.9\n");

    assertThat(read.places().get("999001").point()).isEqualTo(point("15.1", "73.9"));
  }

  @Test
  void theOrderOfTheRowsChangesNoPoint() {
    List<String> rows =
        new ArrayList<>(
            List.of(
                "999001,SAMPLE,GOA,15.1,73.9",
                "999001,SAMPLE,GOA,15.4,74.4",
                "999001,SAMPLE,GOA,15.2,74.0",
                "999001,SAMPLE,GOA,15.3,74.2",
                "999001,SAMPLE,GOA,NA,NA",
                "999002,SAMPLE,GOA,15.8,74.8"));
    var first = DirectoryFile.read(POINTS + String.join("\n", rows));
    for (int turn = 0; turn < 20; turn++) {
      Collections.shuffle(rows);
      assertThat(DirectoryFile.read(POINTS + String.join("\n", rows)).places()).isEqualTo(first.places());
    }
    assertThat(first.places().get("999001").point()).isEqualTo(point("15.25", "74.1"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          LUCKNOW                     | Lucknow
          north 24 parganas           | North 24 Parganas
          '  SOUTH   ANDAMAN '        | South Andaman
          DADRA AND NAGAR HAVELI      | Dadra and Nagar Haveli
          AND THE REST                | And The Rest
          SAS NAGAR (MOHALI)          | Sas Nagar (Mohali)
          NORTH-EAST                  | North-East
          """)
  void districtsAreWrittenAsPeopleWriteThem(String written, String tidy) {
    assertThat(DirectoryFile.tidy(written)).isEqualTo(tidy);
  }

  private static Point point(String latitude, String longitude) {
    return new Point(new BigDecimal(latitude), new BigDecimal(longitude));
  }
}
