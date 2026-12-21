package com.polluxkart.inventory.api;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What an import of the directory found and did.
 *
 * @param missingColumn the column that the file lacks, so that nothing was read or changed. Null when the file
 *     could be read
 * @param rows the rows of the file below its line of column names
 * @param pincodes the different pincodes among the rows that could be read
 * @param added pincodes that the shop did not have
 * @param changed pincodes that now have another district, state or point
 * @param unchanged pincodes that the shop had already, exactly as the file says
 * @param notInFile pincodes that the shop has and the file does not. They stay
 * @param inShop pincodes in the shop afterwards
 * @param withoutPoint pincodes in the shop afterwards that have no point, so that no circle covers them
 * @param refused the first of the rows that were refused, in the order of the file
 * @param refusedCount all rows that were refused
 */
public record DirectoryImport(
    @Nullable Column missingColumn,
    int rows,
    int pincodes,
    int added,
    int changed,
    int unchanged,
    int notInFile,
    int inShop,
    int withoutPoint,
    List<Refusal> refused,
    int refusedCount) {

  /** How many refused rows a report names. */
  public static final int NAMED = 20;

  public DirectoryImport {
    refused = List.copyOf(refused);
  }

  /** Nothing of the file was read, because a column is missing. */
  public static DirectoryImport without(Column column, int inShop, int withoutPoint) {
    return new DirectoryImport(column, 0, 0, 0, 0, 0, inShop, inShop, withoutPoint, List.of(), 0);
  }

  public boolean changedAnything() {
    return added + changed > 0;
  }

  /** A column that every file must have. */
  public enum Column {
    PINCODE,
    STATE,
    DISTRICT
  }

  /**
   * One row that did not come in.
   *
   * @param line the number of its line in the file, the line of column names being 1
   * @param value what was wrong, as the file has it, at most 40 letters
   */
  public record Refusal(int line, Problem problem, String value) {}

  public enum Problem {
    /** Not six digits, or the first is 0. */
    NOT_A_PINCODE,
    /** None of the 36 states and union territories. */
    UNKNOWN_STATE,
    /** The district is empty. */
    NO_DISTRICT,
    /** The district has more than 80 letters, which no district of India has. */
    DISTRICT_TOO_LONG,
    /** The row ends before the columns that matter. */
    TOO_FEW_FIELDS,
    /** Rows of one pincode name two states, so it is not known which is right. */
    STATES_DISAGREE
  }
}
