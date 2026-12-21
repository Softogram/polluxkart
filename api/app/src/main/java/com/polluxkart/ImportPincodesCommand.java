package com.polluxkart;

import com.polluxkart.inventory.api.DirectoryImport;
import com.polluxkart.inventory.api.DirectoryImport.Refusal;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/**
 * What {@code java -jar app.jar import-pincodes <file>} runs, next to the shop that is open: it brings in a
 * CSV file of the India Post directory, downloaded from data.gov.in, and says what it did. Running it again
 * with the same file changes nothing, and says so.
 */
final class ImportPincodesCommand {

  static final String NAME = "import-pincodes";

  private static final Logger LOG = LoggerFactory.getLogger(ImportPincodesCommand.class);

  private ImportPincodesCommand() {}

  /** @param file a path, or /dev/stdin for a file that comes through a pipe */
  static void run(String file, String[] args) {
    String content;
    try {
      content = Files.readString(Path.of(file), StandardCharsets.UTF_8);
    } catch (IOException unreadable) {
      throw new UncheckedIOException(
          "The file " + file + " cannot be read as text in UTF-8, so nothing has changed.", unreadable);
    }
    var program =
        new SpringApplicationBuilder(PolluxKartApplication.class)
            .web(WebApplicationType.NONE)
            // So that whoever runs it finds the lines that matter.
            .properties(
                "logging.level.root=warn",
                "logging.level." + ImportPincodesCommand.class.getName() + "=info");
    // Closing it waits until the audit log has the entry.
    try (var shop = program.run(args)) {
      DirectoryImport report = shop.getBean(PincodeDirectoryApi.class).importDirectory(content);
      if (report.missingColumn() != null) {
        throw new IllegalArgumentException(describe(report));
      }
      // One line of the log for each line of the report, because each line of the log is a JSON object.
      describe(report).lines().forEach(LOG::info);
    }
  }

  /** The report, in lines a person reads. */
  static String describe(DirectoryImport report) {
    if (report.missingColumn() != null) {
      String column =
          switch (report.missingColumn()) {
            case PINCODE -> "the pincode, named pincode";
            case STATE -> "the state, named statename or state";
            case DISTRICT -> "the district, named district or districtname";
          };
      return "Nothing was read, and nothing has changed: the first line of the file names no column for "
          + column
          + ".";
    }
    var lines = new StringBuilder();
    lines.append(
        "Read %s of %s from the file.%n"
            .formatted(count(report.rows(), "row"), count(report.pincodes(), "pincode")));
    if (report.changedAnything()) {
      lines.append(
          "Added %s, changed %s, and %s in the shop already as the file says.%n"
              .formatted(
                  count(report.added(), "pincode"),
                  number(report.changed()),
                  report.unchanged() == 1 ? "1 was" : number(report.unchanged()) + " were"));
    } else {
      lines.append(
          "Nothing has changed: %s in the shop already as the file says.%n"
              .formatted(
                  report.unchanged() == 1
                      ? "the 1 pincode was"
                      : "all " + number(report.unchanged()) + " pincodes were"));
    }
    if (report.refusedCount() > 0) {
      lines.append(
          "Refused %s. %s%n"
              .formatted(
                  count(report.refusedCount(), "row"),
                  report.refusedCount() > report.refused().size() ? "The first of them:" : "They are:"));
      report.refused().forEach(refusal -> lines.append("  ").append(sentence(refusal)).append('\n'));
    }
    if (report.notInFile() > 0) {
      lines.append(
          "%s of the shop %s not in this file, and %s as %s.%n"
              .formatted(
                  count(report.notInFile(), "pincode"),
                  report.notInFile() == 1 ? "is" : "are",
                  report.notInFile() == 1 ? "stays" : "stay",
                  report.notInFile() == 1 ? "it is" : "they are"));
    }
    lines.append("%s in the shop now.".formatted(count(report.inShop(), "pincode") + verb(report.inShop())));
    if (report.withoutPoint() > 0) {
      lines.append(
          "%nOf them, %s no point, so no circle covers %s. Add %s to an area by %s."
              .formatted(
                  report.withoutPoint() == 1 ? "1 pincode has" : number(report.withoutPoint()) + " have",
                  report.withoutPoint() == 1 ? "it" : "them",
                  report.withoutPoint() == 1 ? "it" : "them",
                  report.withoutPoint() == 1 ? "its pincode" : "their pincodes"));
    }
    return lines.toString();
  }

  private static String sentence(Refusal refusal) {
    String why =
        switch (refusal.problem()) {
          case NOT_A_PINCODE -> "\"" + refusal.value() + "\" is no pincode";
          case UNKNOWN_STATE -> "the state \"" + refusal.value() + "\" is not one we know";
          case NO_DISTRICT -> "the pincode " + refusal.value() + " has no district";
          case DISTRICT_TOO_LONG -> "the district \"" + refusal.value() + "...\" is too long";
          case TOO_FEW_FIELDS -> "the row ends too early, with " + refusal.value();
          case STATES_DISAGREE ->
              "the pincode " + refusal.value() + " is in two states, so none of its rows came in";
        };
    return "line " + number(refusal.line()) + ": " + why;
  }

  private static String verb(int number) {
    return number == 1 ? " is" : " are";
  }

  private static String count(int number, String what) {
    return number(number) + " " + what + (number == 1 ? "" : "s");
  }

  /** As people in India write it: 1,65,627. Java's own format for India groups by threes. */
  private static String number(int number) {
    String digits = Integer.toString(number);
    if (digits.length() <= 3) {
      return digits;
    }
    String lastThree = digits.substring(digits.length() - 3);
    String rest = digits.substring(0, digits.length() - 3);
    return rest.replaceAll("(\\d)(?=(\\d\\d)+$)", "$1,") + "," + lastThree;
  }
}
