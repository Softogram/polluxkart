package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.api.DirectoryImport.Column;
import com.polluxkart.inventory.api.DirectoryImport.Problem;
import com.polluxkart.inventory.api.DirectoryImport.Refusal;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.shared.IndianState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * Reads a CSV file of the India Post directory: one row for each post office, with its pincode, district and
 * state. It finds the columns by their names, refuses the rows it cannot read, and makes one place of each
 * pincode. The result does not depend on the order of the rows.
 */
final class DirectoryFile {

  /** The longest district that the database takes. */
  static final int LONGEST_DISTRICT = 80;

  private static final Map<Column, Set<String>> NAMES =
      Map.of(
          Column.PINCODE, Set.of("pincode"),
          Column.STATE, Set.of("statename", "state"),
          Column.DISTRICT, Set.of("district", "districtname"));

  private static final Set<String> SMALL_WORDS = Set.of("and", "of");

  /**
   * @param missingColumn the first column that the file lacks, or null
   * @param rows the rows below the line of column names, without empty lines
   * @param places one for each pincode that came through, in the order of the pincodes
   * @param refused every row that did not, in the order of the file
   */
  record Read(
      @Nullable Column missingColumn, int rows, Map<String, PincodePlace> places, List<Refusal> refused) {}

  private DirectoryFile() {}

  static Read read(String file) {
    List<Csv.Row> rows = Csv.rows(file);
    if (rows.isEmpty()) {
      return new Read(Column.PINCODE, 0, Map.of(), List.of());
    }
    Map<Column, Integer> columns = columnsOf(rows.getFirst());
    for (Column column : Column.values()) {
      if (!columns.containsKey(column)) {
        return new Read(column, 0, Map.of(), List.of());
      }
    }
    int pincodeAt = columns.get(Column.PINCODE);
    int stateAt = columns.get(Column.STATE);
    int districtAt = columns.get(Column.DISTRICT);
    int needed = Math.max(pincodeAt, Math.max(stateAt, districtAt)) + 1;

    List<Refusal> refused = new ArrayList<>();
    Map<String, Rows> byPincode = new HashMap<>();
    int count = 0;
    for (Csv.Row row : rows.subList(1, rows.size())) {
      if (row.isEmpty()) {
        continue;
      }
      count++;
      List<String> fields = row.fields();
      if (fields.size() < needed) {
        refused.add(refusal(row.line(), Problem.TOO_FEW_FIELDS, fields.size() + " fields"));
        continue;
      }
      String pincode = fields.get(pincodeAt).strip();
      Optional<IndianState> state = StateNames.of(fields.get(stateAt));
      String district = tidy(fields.get(districtAt));
      if (!pincode.matches(Pincode.PATTERN)) {
        refused.add(refusal(row.line(), Problem.NOT_A_PINCODE, pincode));
      } else if (state.isEmpty()) {
        refused.add(refusal(row.line(), Problem.UNKNOWN_STATE, fields.get(stateAt).strip()));
      } else if (district.isEmpty()) {
        refused.add(refusal(row.line(), Problem.NO_DISTRICT, pincode));
      } else if (district.length() > LONGEST_DISTRICT) {
        refused.add(refusal(row.line(), Problem.DISTRICT_TOO_LONG, fields.get(districtAt).strip()));
      } else {
        byPincode.computeIfAbsent(pincode, any -> new Rows()).add(row.line(), state.get(), district);
      }
    }

    Map<String, PincodePlace> places = new TreeMap<>();
    byPincode.forEach(
        (pincode, its) -> {
          if (its.lineOfSecondState > 0) {
            refused.add(refusal(its.lineOfSecondState, Problem.STATES_DISAGREE, pincode));
          } else {
            places.put(pincode, new PincodePlace(its.mostNamedDistrict(), Objects.requireNonNull(its.state)));
          }
        });
    refused.sort(Comparator.comparingInt(Refusal::line));
    return new Read(null, count, places, refused);
  }

  /** "LUCKNOW" is "Lucknow", and "NORTH 24 PARGANAS" is "North 24 Parganas". */
  static String tidy(String district) {
    String[] words = district.strip().toLowerCase(Locale.ROOT).split("\\s+");
    StringBuilder tidy = new StringBuilder();
    for (int i = 0; i < words.length; i++) {
      String word = words[i];
      if (i > 0) {
        tidy.append(' ');
      }
      if (i > 0 && SMALL_WORDS.contains(word)) {
        tidy.append(word);
        continue;
      }
      boolean wordBegins = true;
      for (char letter : word.toCharArray()) {
        tidy.append(wordBegins ? Character.toUpperCase(letter) : letter);
        wordBegins = !Character.isLetterOrDigit(letter);
      }
    }
    return tidy.toString();
  }

  private static Map<Column, Integer> columnsOf(Csv.Row names) {
    Map<Column, Integer> columns = new LinkedHashMap<>();
    for (int at = 0; at < names.fields().size(); at++) {
      String name = names.fields().get(at).strip().toLowerCase(Locale.ROOT);
      for (var column : NAMES.entrySet()) {
        if (column.getValue().contains(name)) {
          columns.putIfAbsent(column.getKey(), at);
        }
      }
    }
    return columns;
  }

  private static Refusal refusal(int line, Problem problem, String value) {
    return new Refusal(line, problem, value.length() > 40 ? value.substring(0, 40) : value);
  }

  /** The rows of one pincode. */
  private static final class Rows {
    private @Nullable IndianState state;
    private int lineOfSecondState;
    private final Map<String, Integer> districts = new HashMap<>();

    void add(int line, IndianState itsState, String district) {
      if (state == null) {
        state = itsState;
      } else if (state != itsState && lineOfSecondState == 0) {
        lineOfSecondState = line;
      }
      districts.merge(district, 1, Integer::sum);
    }

    /** On a tie, the first in the alphabet, so that the order of the rows changes nothing. */
    String mostNamedDistrict() {
      return districts.entrySet().stream()
          .min(
              Comparator.<Map.Entry<String, Integer>>comparingInt(entry -> -entry.getValue())
                  .thenComparing(Map.Entry::getKey))
          .orElseThrow()
          .getKey();
    }
  }
}
