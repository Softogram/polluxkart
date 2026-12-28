package com.polluxkart.invoice;

import com.polluxkart.People.Person;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;

/** The export for the accountant (#158) as an admin downloads it: each file by its name, and its rows by their headings. */
public record Gstr1Zip(Map<String, String> files) {

  public static final String ADDRESS = "/api/v1/admin/invoices/gstr-1";

  /**
   * @param month such as 2026-12
   * @param span MONTH or QUARTER
   */
  public static Gstr1Zip of(Person admin, String month, String span) {
    return unzipped(admin.browser().downloadWith(ADDRESS, Map.of("month", month, "span", span)));
  }

  public static Gstr1Zip unzipped(byte[] zip) {
    var files = new LinkedHashMap<String, String>();
    try (var entries = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
      for (var entry = entries.getNextEntry(); entry != null; entry = entries.getNextEntry()) {
        files.put(entry.getName(), new String(entries.readAllBytes(), StandardCharsets.UTF_8));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return new Gstr1Zip(files);
  }

  /** The rows of this file, each cell under its heading. The writer refuses commas and quotes in a cell. */
  public List<Map<String, String>> rowsOf(String file) {
    List<String> lines = files.get(file).lines().toList();
    String[] headings = lines.getFirst().split(",", -1);
    var rows = new ArrayList<Map<String, String>>();
    for (String line : lines.subList(1, lines.size())) {
      String[] cells = line.split(",", -1);
      var row = new LinkedHashMap<String, String>();
      for (int i = 0; i < headings.length; i++) {
        row.put(headings[i], cells[i]);
      }
      rows.add(row);
    }
    return rows;
  }

  /** This column of the file, row by row. */
  public List<String> column(String file, String heading) {
    return rowsOf(file).stream().map(row -> row.get(heading)).toList();
  }

  /** Such as -999.05 as -99905 paise. */
  public static long paise(String rupees) {
    return new BigDecimal(rupees).movePointRight(2).longValueExact();
  }

  /** What this column of the file adds up to, in paise. */
  public long sum(String file, String heading) {
    return column(file, heading).stream().mapToLong(Gstr1Zip::paise).sum();
  }
}
