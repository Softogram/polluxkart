package com.polluxkart.invoice.internal.gstr1;

import static com.polluxkart.invoice.internal.gstr1.Sales.GSTIN;
import static com.polluxkart.invoice.internal.gstr1.Sales.GSTIN_OF_KARNATAKA;
import static com.polluxkart.invoice.internal.gstr1.Sales.KARNATAKA;
import static com.polluxkart.invoice.internal.gstr1.Sales.PHONES;
import static com.polluxkart.invoice.internal.gstr1.Sales.UP;
import static com.polluxkart.invoice.internal.gstr1.Sales.challan;
import static com.polluxkart.invoice.internal.gstr1.Sales.creditNote;
import static com.polluxkart.invoice.internal.gstr1.Sales.inTheState;
import static com.polluxkart.invoice.internal.gstr1.Sales.invoice;
import static com.polluxkart.invoice.internal.gstr1.Sales.largePhone;
import static com.polluxkart.invoice.internal.gstr1.Sales.noon;
import static com.polluxkart.invoice.internal.gstr1.Sales.smallPhone;
import static com.polluxkart.invoice.internal.gstr1.Sales.smallPhoneAtHome;
import static com.polluxkart.invoice.internal.gstr1.Sales.toAnotherState;
import static com.polluxkart.invoice.internal.gstr1.Sales.under;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.invoice.api.IssueInvoice.Kind;
import com.polluxkart.invoice.internal.FinancialYear;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

/**
 * The files for the accountant, letter by letter (#158), with the delivery challans of #434. The expected amounts were worked out by a program of their own
 * and by hand, and not by the shop's code. The ids are those of the test plan.
 */
class Gstr1FilesTest {

  private static final Money ONE_LAKH = new Money(1_00_000_00);
  private static final Period DECEMBER = Period.of(YearMonth.of(2026, 12), Period.Span.MONTH);
  private static final Instant JANUARY = noon("2027-01-04");

  private static Instant inIndia(String day, String time) {
    return LocalDate.parse(day).atTime(LocalTime.parse(time)).atZone(FinancialYear.INDIA).toInstant();
  }

  /** A month with everything that can happen: each table, two rates, both fees, exactly ₹1 lakh, a late credit note. */
  private static List<Document> aFullMonth() {
    Document toKarnataka = invoice(102, noon("2026-12-04"), KARNATAKA, largePhone());
    return List.of(
        invoice(101, inIndia("2026-12-01", "00:00"), UP, inTheState(PHONES, 1800, 1, 1_18_000_00, 1_00_000_00)),
        toKarnataka,
        invoice(
            103,
            noon("2026-12-09"),
            KARNATAKA,
            toAnotherState(Kind.GOODS, PHONES, 1800, 1, 2570_33, 2178_25),
            toAnotherState(Kind.GOODS, "8504", 500, 2, 427_67, 407_30),
            toAnotherState(Kind.DELIVERY_FEE, null, 1800, 1, 42_01, 35_60),
            toAnotherState(Kind.DELIVERY_FEE, null, 500, 1, 6_99, 6_66),
            toAnotherState(Kind.CASH_FEE, null, 1800, 1, 50_00, 42_37)),
        invoice(
            104, noon("2026-12-20"), IndianState.DELHI, toAnotherState(Kind.GOODS, PHONES, 1800, 1, 1_00_000_00, 84_745_76)),
        invoice(
            105,
            inIndia("2026-12-31", "23:59:59"),
            IndianState.MAHARASHTRA,
            largePhone(),
            toAnotherState(Kind.GOODS, "392690", 500, 1, 2999_00, 2856_19)),
        creditNote(7, noon("2026-12-15"), toKarnataka),
        creditNote(8, noon("2026-12-16"), invoice(44, noon("2026-10-05"), UP, smallPhoneAtHome())),
        creditNote(9, noon("2026-12-17"), invoice(90, noon("2026-11-10"), IndianState.GOA, smallPhone())),
        creditNote(10, noon("2026-12-18"), invoice(500, noon("2026-03-10"), UP, smallPhoneAtHome())));
  }

  /** G1: every file of a full month. */
  @Test
  void aFullMonthGivesTheseFiles() throws IOException {
    byte[] zip = Gstr1Files.zipped(DECEMBER, aFullMonth(), List.of(), ONE_LAKH, JANUARY);
    // To look at, and to open in a spreadsheet.
    Path folder = Files.createDirectories(Path.of("target", "gstr-1"));
    Files.write(folder.resolve("gstr-1-2026-12.zip"), zip);

    Map<String, String> files = unzipped(zip);

    assertThat(files.keySet())
        .containsExactly(
            "read-me.txt", "b2cl.csv", "b2cs.csv", "cdnur.csv", "hsn(b2c).csv", "docs.csv", "documents.csv", "summary.csv");
    assertThat(files.get("b2cl.csv"))
        .isEqualTo(
            lines(
                """
                Invoice Number,Invoice date,Invoice Value,Place Of Supply,Applicable % of Tax Rate,Rate,Taxable Value,Cess Amount,E-Commerce GSTIN
                PK/26-27/000102,04-Dec-2026,118000.00,29-Karnataka,,18.00,100000.00,0.00,
                PK/26-27/000105,31-Dec-2026,120999.00,27-Maharashtra,,5.00,2856.19,0.00,
                PK/26-27/000105,31-Dec-2026,120999.00,27-Maharashtra,,18.00,100000.00,0.00,
                """));
    assertThat(files.get("b2cs.csv"))
        .isEqualTo(
            lines(
                """
                Type,Place Of Supply,Applicable % of Tax Rate,Rate,Taxable Value,Cess Amount,E-Commerce GSTIN
                OE,07-Delhi,,18.00,84745.76,0.00,
                OE,09-Uttar Pradesh,,18.00,99153.39,0.00,
                OE,29-Karnataka,,5.00,413.96,0.00,
                OE,29-Karnataka,,18.00,2256.22,0.00,
                OE,30-Goa,,18.00,-846.61,0.00,
                """));
    assertThat(files.get("cdnur.csv"))
        .isEqualTo(
            lines(
                """
                UR Type,Note Number,Note Date,Note Type,Place Of Supply,Note Value,Applicable % of Tax Rate,Rate,Taxable Value,Cess Amount
                B2CL,CN/26-27/000007,15-Dec-2026,C,29-Karnataka,118000.00,,18.00,100000.00,0.00
                """));
    assertThat(files.get("hsn(b2c).csv"))
        .isEqualTo(
            lines(
                """
                HSN,Description,UQC,Total Quantity,Total Value,Rate,Taxable Value,Integrated Tax Amount,Central Tax Amount,State/UT Tax Amount,Cess Amount
                392690,,PCS-PIECES,1.00,2999.00,5.00,2856.19,142.81,0.00,0.00,0.00
                8504,,PCS-PIECES,2.00,427.67,5.00,407.30,20.37,0.00,0.00,0.00
                85171300,,PCS-PIECES,2.00,336572.33,18.00,285230.79,33493.93,8923.80,8923.81,0.00
                ,Delivery fee,NA,0.00,6.99,5.00,6.66,0.33,0.00,0.00,0.00
                ,Delivery fee,NA,0.00,42.01,18.00,35.60,6.41,0.00,0.00,0.00
                ,Fee for cash on delivery,NA,0.00,50.00,18.00,42.37,7.63,0.00,0.00,0.00
                """));
    assertThat(files.get("docs.csv"))
        .isEqualTo(
            lines(
                """
                Nature of Document,Sr. No. From,Sr. No. To,Total Number,Cancelled
                Invoices for outward supply,PK/26-27/000101,PK/26-27/000105,5,0
                Credit Note,CN/26-27/000007,CN/26-27/000010,4,0
                """));
    assertThat(files.get("documents.csv"))
        .isEqualTo(
            lines(
                """
                GSTIN,Document,Number,Date,Invoice Taken Back,Date Of That Invoice,Place Of Supply,Table,Rate,Value,Taxable Value,Integrated Tax Amount,Central Tax Amount,State/UT Tax Amount
                09AAAAA0000A1Z0,Invoice,PK/26-27/000101,01-Dec-2026,,,09-Uttar Pradesh,b2cs,18.00,118000.00,100000.00,0.00,9000.00,9000.00
                09AAAAA0000A1Z0,Invoice,PK/26-27/000102,04-Dec-2026,,,29-Karnataka,b2cl,18.00,118000.00,100000.00,18000.00,0.00,0.00
                09AAAAA0000A1Z0,Invoice,PK/26-27/000103,09-Dec-2026,,,29-Karnataka,b2cs,5.00,434.66,413.96,20.70,0.00,0.00
                09AAAAA0000A1Z0,Invoice,PK/26-27/000103,09-Dec-2026,,,29-Karnataka,b2cs,18.00,2662.34,2256.22,406.12,0.00,0.00
                09AAAAA0000A1Z0,Invoice,PK/26-27/000104,20-Dec-2026,,,07-Delhi,b2cs,18.00,100000.00,84745.76,15254.24,0.00,0.00
                09AAAAA0000A1Z0,Invoice,PK/26-27/000105,31-Dec-2026,,,27-Maharashtra,b2cl,5.00,2999.00,2856.19,142.81,0.00,0.00
                09AAAAA0000A1Z0,Invoice,PK/26-27/000105,31-Dec-2026,,,27-Maharashtra,b2cl,18.00,118000.00,100000.00,18000.00,0.00,0.00
                09AAAAA0000A1Z0,Credit note,CN/26-27/000007,15-Dec-2026,PK/26-27/000102,04-Dec-2026,29-Karnataka,cdnur,18.00,-118000.00,-100000.00,-18000.00,0.00,0.00
                09AAAAA0000A1Z0,Credit note,CN/26-27/000008,16-Dec-2026,PK/26-27/000044,05-Oct-2026,09-Uttar Pradesh,b2cs,18.00,-999.00,-846.61,0.00,-76.20,-76.19
                09AAAAA0000A1Z0,Credit note,CN/26-27/000009,17-Dec-2026,PK/26-27/000090,10-Nov-2026,30-Goa,b2cs,18.00,-999.00,-846.61,-152.39,0.00,0.00
                09AAAAA0000A1Z0,Credit note,CN/26-27/000010,18-Dec-2026,PK/25-26/000500,10-Mar-2026,09-Uttar Pradesh,late,18.00,-999.00,-846.61,0.00,-76.20,-76.19
                """));
    assertThat(files.get("summary.csv"))
        .isEqualTo(
            lines(
                """
                Sum,Documents,Value,Taxable Value,Integrated Tax Amount,Central Tax Amount,State/UT Tax Amount
                Invoices,5,460096.00,390272.13,51823.87,9000.00,9000.00
                Credit notes,4,-120997.00,-102539.83,-18152.39,-152.40,-152.38
                Invoices minus credit notes,9,339099.00,287732.30,33671.48,8847.60,8847.62
                Table 5 - b2cl,2,238999.00,202856.19,36142.81,0.00,0.00
                Table 7 - b2cs,5,219099.00,185722.72,15528.67,8923.80,8923.81
                Table 9B - cdnur,1,-118000.00,-100000.00,-18000.00,0.00,0.00
                Tables 5 and 7 and 9B together,8,340098.00,288578.91,33671.48,8923.80,8923.81
                Table 12 - hsn,8,340098.00,288578.91,33671.48,8923.80,8923.81
                Late credit notes - in no table,1,-999.00,-846.61,0.00,-76.20,-76.19
                Delivery challans - only in table 13,0,0.00,0.00,0.00,0.00,0.00
                """));
    assertThat(files.get("read-me.txt"))
        .startsWith(
            lines(
                """
                Numbers for GSTR-1: December 2026
                GSTIN: 09AAAAA0000A1Z0
                Made on 4 January 2027, 12:00, by the clocks in India.

                Every amount is a sum of what stands on the invoices and credit notes.\
                """))
        .contains("Table 5: sales to another state above Rs 1,00,000.00, GST included, one by one");
  }

  /** G2: the same documents always give the same files, byte for byte. */
  @Test
  void theSameMonthGivesTheSameBytes() {
    assertThat(Gstr1Files.zipped(DECEMBER, aFullMonth(), List.of(), ONE_LAKH, JANUARY))
        .isEqualTo(Gstr1Files.zipped(DECEMBER, aFullMonth(), List.of(), ONE_LAKH, JANUARY));
  }

  /** G3: a month without a sale gives every file with its headings, because the shop files a return all the same. */
  @Test
  void aMonthWithoutADocumentGivesTheHeadings() throws IOException {
    Map<String, String> files = unzipped(Gstr1Files.zipped(DECEMBER, List.of(), List.of(), ONE_LAKH, JANUARY));

    assertThat(files).hasSize(8);
    for (String table : List.of("b2cl.csv", "b2cs.csv", "cdnur.csv", "hsn(b2c).csv", "docs.csv", "documents.csv")) {
      assertThat(files.get(table)).as(table).matches("[^\r\n]+\r\n");
    }
    assertThat(files.get("summary.csv").lines().skip(1))
        .hasSize(10)
        .allSatisfy(row -> assertThat(row).endsWith(",0,0.00,0.00,0.00,0.00,0.00"));
    assertThat(files.get("read-me.txt")).contains("GSTIN: none, because nothing was issued\r\n");
  }

  /** G4: until midnight in India after the last day, the read-me says that more can follow. */
  @Test
  void aPeriodThatStillRunsSaysSo() throws IOException {
    String more = "\r\nThis period is not over yet, so more can follow.\r\n";
    Instant end = Instant.parse("2026-12-31T18:30:00Z");

    assertThat(
            unzipped(Gstr1Files.zipped(DECEMBER, List.of(), List.of(), ONE_LAKH, end.minusSeconds(1)))
                .get("read-me.txt"))
        .contains(more);
    assertThat(unzipped(Gstr1Files.zipped(DECEMBER, List.of(), List.of(), ONE_LAKH, end)).get("read-me.txt"))
        .doesNotContain(more);
  }

  /** G5: a shop that moved in the middle of the month files two returns, so nothing of the two is mixed. */
  @Test
  void eachGstinHasAFolderOfItsOwn() throws IOException {
    Document before = invoice(1, noon("2026-12-02"), KARNATAKA, smallPhone());
    Document after = under(GSTIN_OF_KARNATAKA, invoice(2, noon("2026-12-20"), UP, smallPhoneAtHome()));
    // It takes an invoice of the first GSTIN back after the shop moved.
    Document note = creditNote(1, noon("2026-12-21"), invoice(3, noon("2026-11-20"), UP, smallPhoneAtHome()));

    Map<String, String> files =
        unzipped(Gstr1Files.zipped(DECEMBER, List.of(before, after, note), List.of(), ONE_LAKH, JANUARY));

    assertThat(files).hasSize(16);
    assertThat(files.keySet()).allMatch(name -> name.startsWith(GSTIN + "/") || name.startsWith(GSTIN_OF_KARNATAKA + "/"));
    assertThat(files.get(GSTIN + "/documents.csv"))
        .contains(before.number(), note.number())
        .doesNotContain(GSTIN_OF_KARNATAKA, after.number() + ",");
    assertThat(files.get(GSTIN_OF_KARNATAKA + "/documents.csv")).contains(after.number()).doesNotContain(GSTIN);
    assertThat(files.get(GSTIN + "/read-me.txt")).contains("GSTIN: " + GSTIN + "\r\n");
    assertThat(files.get(GSTIN_OF_KARNATAKA + "/read-me.txt")).contains("GSTIN: " + GSTIN_OF_KARNATAKA + "\r\n");
  }

  /** #434 G1: the challans of the month stand in table 13 as its row 12, after the invoices and the credit notes. */
  @Test
  void theChallansStandInTableThirteen() throws IOException {
    Map<String, String> files =
        unzipped(Gstr1Files.zipped(DECEMBER, aFullMonth(), threeChallans(), ONE_LAKH, JANUARY));

    assertThat(files.get("docs.csv"))
        .isEqualTo(
            lines(
                """
                Nature of Document,Sr. No. From,Sr. No. To,Total Number,Cancelled
                Invoices for outward supply,PK/26-27/000101,PK/26-27/000105,5,0
                Credit Note,CN/26-27/000007,CN/26-27/000010,4,0
                Delivery Challan in cases other than by way of supply (excluding at S no. 9 to 11),DC/26-27/000003,DC/26-27/000005,3,0
                """));
    assertThat(files.get("summary.csv"))
        .endsWith(
            lines(
                """
                Late credit notes - in no table,1,-999.00,-846.61,0.00,-76.20,-76.19
                Delivery challans - only in table 13,3,195606.53,195606.53,0.00,0.00,0.00
                """));
  }

  /** #434 G3: challans change table 13 and the summary, and no other file, by a single byte. */
  @Test
  void theChallansChangeNoTableOfSales() throws IOException {
    Map<String, String> without = unzipped(Gstr1Files.zipped(DECEMBER, aFullMonth(), List.of(), ONE_LAKH, JANUARY));
    Map<String, String> with = unzipped(Gstr1Files.zipped(DECEMBER, aFullMonth(), threeChallans(), ONE_LAKH, JANUARY));

    assertThat(with.keySet()).isEqualTo(without.keySet());
    without.forEach(
        (name, text) -> {
          if (name.equals("docs.csv") || name.equals("summary.csv")) {
            assertThat(with.get(name)).as(name).isNotEqualTo(text);
          } else {
            assertThat(with.get(name)).as(name).isEqualTo(text);
          }
        });
    assertThat(with.get("documents.csv")).doesNotContain("DC/");
    assertThat(with.get("read-me.txt"))
        .contains("A delivery challan sends goods again free of charge, in place of goods sold on an invoice.\r\n");
  }

  /** #434 G4: a shop that moved may send a replacement under its new GSTIN, which has no sale in the month. */
  @Test
  void aGstinWithOnlyChallansHasItsFilesToo() throws IOException {
    Challan moved = challan(GSTIN_OF_KARNATAKA, 1, noon("2026-12-28"), 2178_25);

    Map<String, String> files =
        unzipped(Gstr1Files.zipped(DECEMBER, aFullMonth(), List.of(moved), ONE_LAKH, JANUARY));

    assertThat(files).hasSize(16);
    String folder = GSTIN_OF_KARNATAKA + "/";
    assertThat(files.get(folder + "docs.csv"))
        .isEqualTo(
            lines(
                """
                Nature of Document,Sr. No. From,Sr. No. To,Total Number,Cancelled
                Delivery Challan in cases other than by way of supply (excluding at S no. 9 to 11),DC/26-27/000001,DC/26-27/000001,1,0
                """));
    for (String table : List.of("b2cl.csv", "b2cs.csv", "cdnur.csv", "hsn(b2c).csv", "documents.csv")) {
      assertThat(files.get(folder + table)).as(table).matches("[^\r\n]+\r\n");
    }
    assertThat(files.get(folder + "summary.csv"))
        .endsWith(lines("Delivery challans - only in table 13,1,2178.25,2178.25,0.00,0.00,0.00\n"));
    assertThat(files.get(folder + "read-me.txt")).contains("GSTIN: " + GSTIN_OF_KARNATAKA + "\r\n");
    assertThat(files.get(GSTIN + "/docs.csv")).doesNotContain("DC/");
    assertThat(files.get(GSTIN + "/summary.csv"))
        .endsWith(lines("Delivery challans - only in table 13,0,0.00,0.00,0.00,0.00,0.00\n"));
  }

  /** Three challans of December, worth Rs 93,428.28, Rs 1,00,000.00 and Rs 2,178.25. */
  private static List<Challan> threeChallans() {
    return List.of(
        challan(GSTIN, 3, inIndia("2026-12-01", "00:00"), 93_428_28),
        challan(GSTIN, 4, noon("2026-12-14"), 1_00_000_00),
        challan(GSTIN, 5, inIndia("2026-12-31", "23:59:59"), 2178_25));
  }

  /** As Windows ends a line, whose spreadsheets the accountant may use. */
  private static String lines(String text) {
    return text.replace("\n", "\r\n");
  }

  private static Map<String, String> unzipped(byte[] zip) throws IOException {
    var files = new LinkedHashMap<String, String>();
    try (var entries = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
      for (var entry = entries.getNextEntry(); entry != null; entry = entries.getNextEntry()) {
        files.put(entry.getName(), new String(entries.readAllBytes(), StandardCharsets.UTF_8));
      }
    }
    return files;
  }
}
