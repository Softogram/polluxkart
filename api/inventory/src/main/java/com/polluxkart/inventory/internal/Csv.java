package com.polluxkart.inventory.internal;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a CSV file into rows and fields, as spreadsheets write it: a field in quotes may hold commas, line
 * breaks and doubled quotes. A mark at the start that some programs write (a byte order mark) is skipped.
 */
final class Csv {

  /**
   * @param line the number of the line where the row begins, the first line being 1
   */
  record Row(int line, List<String> fields) {

    /** A line with nothing on it. */
    boolean isEmpty() {
      return fields.size() == 1 && fields.getFirst().isBlank();
    }
  }

  private Csv() {}

  static List<Row> rows(String text) {
    List<Row> rows = new ArrayList<>();
    List<String> fields = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean quoted = false;
    boolean wasQuoted = false;
    int line = 1;
    int rowBegins = 1;
    int at = text.startsWith("\uFEFF") ? 1 : 0;
    for (; at < text.length(); at++) {
      char letter = text.charAt(at);
      if (quoted) {
        if (letter == '"' && at + 1 < text.length() && text.charAt(at + 1) == '"') {
          field.append('"');
          at++;
        } else if (letter == '"') {
          quoted = false;
        } else {
          if (letter == '\n') {
            line++;
          }
          field.append(letter);
        }
      } else if (letter == '"' && field.isEmpty() && !wasQuoted) {
        quoted = true;
        wasQuoted = true;
      } else if (letter == ',') {
        fields.add(field.toString());
        field.setLength(0);
        wasQuoted = false;
      } else if (letter == '\n' || letter == '\r') {
        // A line ends with \n, \r\n or \r alone.
        if (letter == '\r' && at + 1 < text.length() && text.charAt(at + 1) == '\n') {
          at++;
        }
        fields.add(field.toString());
        rows.add(new Row(rowBegins, List.copyOf(fields)));
        fields.clear();
        field.setLength(0);
        wasQuoted = false;
        line++;
        rowBegins = line;
      } else {
        field.append(letter);
      }
    }
    if (!field.isEmpty() || !fields.isEmpty() || wasQuoted) {
      fields.add(field.toString());
      rows.add(new Row(rowBegins, List.copyOf(fields)));
    }
    return rows;
  }
}
