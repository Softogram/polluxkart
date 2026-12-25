package com.polluxkart.invoice.internal.paper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureNode;
import org.apache.pdfbox.text.PDFTextStripper;

/** Reads out of a PDF what stands in it, and keeps the PDF for whoever wants to look at it. */
final class ReadBack {

  private static final Path LOOK = Path.of("target/invoices");

  private ReadBack() {}

  /** The whole text of the PDF, which stays in {@code target/invoices} under this name. */
  static String textOf(String name, byte[] pdf) throws IOException {
    return String.join("", pagesOf(kept(name, pdf)));
  }

  static byte[] kept(String name, byte[] pdf) throws IOException {
    Files.write(Files.createDirectories(LOOK).resolve(name + ".pdf"), pdf);
    return pdf;
  }

  /** The text of each page, line by line from the top, as it stands next to each other. */
  static List<String> pagesOf(byte[] pdf) throws IOException {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      var pages = new ArrayList<String>();
      for (int page = 1; page <= document.getNumberOfPages(); page++) {
        var reader = new PDFTextStripper();
        reader.setSortByPosition(true);
        reader.setStartPage(page);
        reader.setEndPage(page);
        pages.add(reader.getText(document).replaceAll("[ \t]+\n", "\n").strip() + "\n");
      }
      return pages;
    }
  }

  static List<String> found(String pattern, String text) {
    return Pattern.compile(pattern).matcher(text).results().map(match -> match.group(1)).toList();
  }

  /** What stands in the PDF for each picture. */
  static List<String> spokenIn(PDStructureNode node) {
    var spoken = new ArrayList<String>();
    for (Object child : node.getKids()) {
      if (child instanceof PDStructureElement element) {
        if (element.getAlternateDescription() != null) {
          spoken.add(element.getAlternateDescription());
        }
        spoken.addAll(spokenIn(element));
      }
    }
    return spoken;
  }
}
