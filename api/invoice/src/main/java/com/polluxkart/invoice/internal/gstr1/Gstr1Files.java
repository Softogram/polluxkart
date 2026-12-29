package com.polluxkart.invoice.internal.gstr1;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.invoice.internal.FinancialYear;
import com.polluxkart.invoice.internal.gstr1.Gstr1.Part;
import com.polluxkart.invoice.internal.gstr1.Gstr1.Section;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jspecify.annotations.Nullable;

/**
 * The files for the accountant, in one ZIP. The first five have the names and the columns of the government's "Returns
 * Offline Tool", so that they can be copied or imported there.
 */
public final class Gstr1Files {

  /** The unit in which the shop counts everything it sells, as the offline tool writes it. */
  private static final String PIECES = "PCS-PIECES";

  /** What the offline tool writes for services, which are not counted. */
  private static final String NO_UNIT = "NA";

  private static final String NO_CESS = Csv.rupees(0);

  /** A sale in the shop's own website, and not through a marketplace of somebody else. */
  private static final String OTHER_THAN_E_COMMERCE = "OE";

  private static final DateTimeFormatter MADE =
      DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.ENGLISH).withZone(FinancialYear.INDIA);

  private Gstr1Files() {}

  /**
   * @param documents of this period, the invoices first, each kind in the order of its numbers
   * @param challans of this period, in the order of their numbers
   * @param largeAbove a sale to another state is listed by itself when it is above this, GST included
   * @throws IllegalStateException when the tables do not add up to the documents
   */
  public static byte[] zipped(
      Period period, List<Document> documents, List<Challan> challans, Money largeAbove, Instant now) {
    // A shop that moved to another state may send a replacement under the new GSTIN of a sale under the old one.
    var gstins =
        new TreeSet<>(Stream.concat(documents.stream().map(Document::gstin), challans.stream().map(Challan::gstin)).toList());
    var files = new LinkedHashMap<String, String>();
    if (gstins.isEmpty()) {
      files.putAll(filesOf(period, null, List.of(), List.of(), largeAbove, now));
    }
    for (String gstin : gstins) {
      // Each GSTIN files a return of its own, so two are never mixed.
      String folder = gstins.size() == 1 ? "" : gstin + "/";
      filesOf(
              period,
              gstin,
              documents.stream().filter(document -> document.gstin().equals(gstin)).toList(),
              challans.stream().filter(challan -> challan.gstin().equals(gstin)).toList(),
              largeAbove,
              now)
          .forEach((name, text) -> files.put(folder + name, text));
    }
    return zip(files, now);
  }

  private static Map<String, String> filesOf(
      Period period,
      @Nullable String gstin,
      List<Document> documents,
      List<Challan> challans,
      Money largeAbove,
      Instant now) {
    Gstr1 gstr1 = Gstr1.of(documents, challans, largeAbove);
    var files = new LinkedHashMap<String, String>();
    files.put("read-me.txt", readMe(period, gstin, largeAbove, now));
    files.put("b2cl.csv", largeSales(gstr1));
    files.put("b2cs.csv", otherSales(gstr1));
    files.put("cdnur.csv", creditNotesOverLargeSales(gstr1));
    files.put("hsn(b2c).csv", goods(gstr1));
    files.put("docs.csv", numbers(gstr1));
    files.put("documents.csv", everyDocument(gstr1));
    files.put("summary.csv", summary(gstr1, documents, challans));
    return files;
  }

  private static String largeSales(Gstr1 gstr1) {
    var table =
        new Csv(
            "Invoice Number", "Invoice date", "Invoice Value", "Place Of Supply", "Applicable % of Tax Rate", "Rate",
            "Taxable Value", "Cess Amount", "E-Commerce GSTIN");
    for (Part part : in(Section.B2CL, gstr1)) {
      Document invoice = part.document();
      table.row(
          invoice.number(),
          Csv.day(invoice.issuedAt()),
          Csv.rupees(invoice.sums().value()),
          named(invoice.placeOfSupply()),
          Csv.NOTHING,
          Csv.percent(part.rateBps()),
          Csv.rupees(part.amounts().taxable()),
          NO_CESS,
          Csv.NOTHING);
    }
    return table.toString();
  }

  private static String otherSales(Gstr1 gstr1) {
    var table =
        new Csv(
            "Type", "Place Of Supply", "Applicable % of Tax Rate", "Rate", "Taxable Value", "Cess Amount",
            "E-Commerce GSTIN");
    gstr1
        .others()
        .forEach(
            (row, amounts) ->
                table.row(
                    OTHER_THAN_E_COMMERCE,
                    named(row.place()),
                    Csv.NOTHING,
                    Csv.percent(row.rateBps()),
                    Csv.rupees(amounts.taxable()),
                    NO_CESS,
                    Csv.NOTHING));
    return table.toString();
  }

  private static String creditNotesOverLargeSales(Gstr1 gstr1) {
    var table =
        new Csv(
            "UR Type", "Note Number", "Note Date", "Note Type", "Place Of Supply", "Note Value",
            "Applicable % of Tax Rate", "Rate", "Taxable Value", "Cess Amount");
    for (Part part : in(Section.CDNUR, gstr1)) {
      Document note = part.document();
      table.row(
          "B2CL",
          note.number(),
          Csv.day(note.issuedAt()),
          // A credit note. Its type says already that it takes away, so its amounts have no minus.
          "C",
          named(note.placeOfSupply()),
          Csv.rupees(note.sums().value()),
          Csv.NOTHING,
          Csv.percent(part.rateBps()),
          Csv.rupees(part.amounts().negated().taxable()),
          NO_CESS);
    }
    return table.toString();
  }

  private static String goods(Gstr1 gstr1) {
    var table =
        new Csv(
            "HSN", "Description", "UQC", "Total Quantity", "Total Value", "Rate", "Taxable Value",
            "Integrated Tax Amount", "Central Tax Amount", "State/UT Tax Amount", "Cess Amount");
    gstr1
        .goods()
        .forEach(
            (row, counted) ->
                table.row(
                    row.hsn() == null ? Csv.NOTHING : row.hsn(),
                    switch (row.kind()) {
                      // The code says what they are. Names of products are typed by people, so they stay out.
                      case GOODS -> Csv.NOTHING;
                      case DELIVERY_FEE -> "Delivery fee";
                      case CASH_FEE -> "Fee for cash on delivery";
                    },
                    row.kind() == IssueInvoice.Kind.GOODS ? PIECES : NO_UNIT,
                    Csv.rupees(Math.multiplyExact(counted.quantity(), 100)),
                    Csv.rupees(counted.amounts().value()),
                    Csv.percent(row.rateBps()),
                    Csv.rupees(counted.amounts().taxable()),
                    Csv.rupees(counted.amounts().igst()),
                    Csv.rupees(counted.amounts().cgst()),
                    Csv.rupees(counted.amounts().sgst()),
                    NO_CESS));
    return table.toString();
  }

  private static String numbers(Gstr1 gstr1) {
    var table = new Csv("Nature of Document", "Sr. No. From", "Sr. No. To", "Total Number", "Cancelled");
    for (Gstr1.Run run : gstr1.runs()) {
      table.row(
          // The words of table 13 in the form, rows 1, 5 and 12.
          switch (run.first().nature()) {
            case INVOICES -> "Invoices for outward supply";
            case CREDIT_NOTES -> "Credit Note";
            case DELIVERY_CHALLANS -> "Delivery Challan in cases other than by way of supply (excluding at S no. 9 to 11)";
          },
          run.first().number(),
          run.last().number(),
          Long.toString(run.count()),
          // The shop cancels no number: a credit note takes an invoice back.
          "0");
    }
    return table.toString();
  }

  private static String everyDocument(Gstr1 gstr1) {
    var table =
        new Csv(
            "GSTIN", "Document", "Number", "Date", "Invoice Taken Back", "Date Of That Invoice", "Place Of Supply",
            "Table", "Rate", "Value", "Taxable Value", "Integrated Tax Amount", "Central Tax Amount",
            "State/UT Tax Amount");
    for (Part part : gstr1.parts()) {
      Document document = part.document();
      boolean isInvoice = document.kind() == Document.Kind.INVOICE;
      table.row(
          document.gstin(),
          isInvoice ? "Invoice" : "Credit note",
          document.number(),
          Csv.day(document.issuedAt()),
          isInvoice ? Csv.NOTHING : document.sale().number(),
          isInvoice ? Csv.NOTHING : Csv.day(document.sale().issuedAt()),
          named(document.placeOfSupply()),
          part.section().name().toLowerCase(Locale.ROOT),
          Csv.percent(part.rateBps()),
          Csv.rupees(part.amounts().value()),
          Csv.rupees(part.amounts().taxable()),
          Csv.rupees(part.amounts().igst()),
          Csv.rupees(part.amounts().cgst()),
          Csv.rupees(part.amounts().sgst()));
    }
    return table.toString();
  }

  private static String summary(Gstr1 gstr1, List<Document> documents, List<Challan> challans) {
    var table =
        new Csv(
            "Sum", "Documents", "Value", "Taxable Value", "Integrated Tax Amount", "Central Tax Amount",
            "State/UT Tax Amount");
    Amounts issued = Amounts.NOTHING;
    for (Document.Kind kind : Document.Kind.values()) {
      List<Document> its = documents.stream().filter(document -> document.kind() == kind).toList();
      Amounts sums = Gstr1.sum(its.stream().map(document -> document.signed(document.sums())).toList());
      issued = issued.plus(sums);
      add(table, kind == Document.Kind.INVOICE ? "Invoices" : "Credit notes", its.size(), sums);
    }
    add(table, "Invoices minus credit notes", documents.size(), issued);
    add(table, "Table 5 - b2cl", gstr1, Section.B2CL);
    add(table, "Table 7 - b2cs", gstr1, Section.B2CS);
    add(table, "Table 9B - cdnur", gstr1, Section.CDNUR);
    long late = countIn(Section.LATE, gstr1);
    add(table, "Tables 5 and 7 and 9B together", documents.size() - late, gstr1.reported());
    add(table, "Table 12 - hsn", documents.size() - late, gstr1.sumOfGoods());
    add(table, "Late credit notes - in no table", gstr1, Section.LATE);
    long sent = challans.stream().mapToLong(Challan::value).reduce(0, Math::addExact);
    // Their value is what the goods are worth. Nobody pays it, and no GST is charged on it.
    add(table, "Delivery challans - only in table 13", challans.size(), new Amounts(sent, sent, 0, 0, 0));
    return table.toString();
  }

  private static void add(Csv table, String what, Gstr1 gstr1, Section section) {
    add(table, what, countIn(section, gstr1), gstr1.sumOf(section));
  }

  private static void add(Csv table, String what, long documents, Amounts sums) {
    table.row(
        what,
        Long.toString(documents),
        Csv.rupees(sums.value()),
        Csv.rupees(sums.taxable()),
        Csv.rupees(sums.igst()),
        Csv.rupees(sums.cgst()),
        Csv.rupees(sums.sgst()));
  }

  private static List<Part> in(Section section, Gstr1 gstr1) {
    return gstr1.parts().stream().filter(part -> part.section() == section).toList();
  }

  private static long countIn(Section section, Gstr1 gstr1) {
    return in(section, gstr1).stream().map(part -> part.document().number()).distinct().count();
  }

  /** As the offline tool writes a state, such as 09-Uttar Pradesh. */
  private static String named(IndianState state) {
    return state.gstCode() + "-" + state.inWords();
  }

  private static String readMe(Period period, @Nullable String gstin, Money largeAbove, Instant now) {
    String text =
        """
        Numbers for GSTR-1: %s
        GSTIN: %s
        Made on %s, by the clocks in India.
        %s
        Every amount is a sum of what stands on the invoices and credit notes. Nothing was worked out again.
        A credit note counts in the period in which it was issued, also when its invoice is older.

        For the return, with the columns of the government's Returns Offline Tool:
          b2cl.csv       Table 5: sales to another state above Rs %s, GST included, one by one
          b2cs.csv       Table 7: all other sales by state and rate, minus what came back
          cdnur.csv      Table 9B: credit notes over sales of table 5
          hsn(b2c).csv   Table 12: the same sales by HSN code and rate, minus what came back
          docs.csv       Table 13: the numbers that were used, also those of delivery challans

        For checking:
          documents.csv  Every invoice and credit note, one row for each GST rate in it
          summary.csv    The sums of the documents beside the sums of the tables

        Please look at these:
          - A sum can be below zero, when more came back than was sold. Then it has a minus.
          - The delivery fee and the fee for cash on delivery have no HSN code. Please fill it in.
          - A credit note after 30 November that follows the financial year of its invoice is marked "late".
            It stands in no table, because the law no longer lets it lower the tax. Please decide what to do.
          - The portal works the tax out from the sums, which can differ by some paise.
            documents.csv and summary.csv have the tax that was charged.
          - Goods without GST would stand here with the rate 0.00. The return wants them in table 8.
          - A delivery challan sends goods again free of charge, in place of goods sold on an invoice.
            It is no sale, so it stands only in table 13, and summary.csv counts it.
        """
            .formatted(
                period.inWords(),
                gstin == null ? "none, because nothing was issued" : gstin,
                MADE.format(now),
                period.isOverAt(now) ? "" : "This period is not over yet, so more can follow.\n",
                largeAbove.grouped());
    return text.replace("\n", "\r\n");
  }

  private static byte[] zip(Map<String, String> files, Instant now) {
    var bytes = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
      for (var file : files.entrySet()) {
        var entry = new ZipEntry(file.getKey());
        entry.setTimeLocal(LocalDateTime.ofInstant(now, FinancialYear.INDIA));
        zip.putNextEntry(entry);
        zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
    } catch (IOException e) {
      throw new UncheckedIOException("a ZIP in memory cannot fail", e);
    }
    return bytes.toByteArray();
  }
}
