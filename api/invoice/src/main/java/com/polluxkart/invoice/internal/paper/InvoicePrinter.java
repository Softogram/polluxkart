package com.polluxkart.invoice.internal.paper;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfBoxRenderer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.util.Diagnostic;
import com.openhtmltopdf.util.XRLog;
import com.polluxkart.invoice.internal.FinancialYear;
import com.polluxkart.invoice.internal.PrintedInvoice;
import com.polluxkart.shared.OurShop;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.logging.Level;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateSpec;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Makes the PDF of an invoice from {@code invoice.html} (#156). The same invoice always gives the same bytes, so
 * making one twice gives one file.
 */
@Component
public class InvoicePrinter {

  static {
    XRLog.setLoggerImpl(new Silent());
  }

  private final SpringTemplateEngine engine = new SpringTemplateEngine();
  private final String logo;

  InvoicePrinter() {
    var files = new ClassLoaderTemplateResolver(InvoicePrinter.class.getClassLoader());
    files.setPrefix("invoice/");
    files.setCharacterEncoding("UTF-8");
    engine.setTemplateResolver(files);
    try (InputStream file = InvoicePrinter.class.getResourceAsStream("/invoice/logo.png")) {
      if (file == null) {
        throw new IllegalStateException("the program lacks the logo of its invoices");
      }
      logo = Typed.inside("image/png", file.readAllBytes());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * The PDF, on as many pages of A4 as it needs.
   *
   * @throws IllegalStateException when a part of it, such as the signature, could not be put on the page. An invoice
   *     that lacks something is never made
   */
  public byte[] print(PrintedInvoice invoice) {
    String page =
        engine.process(
            new TemplateSpec("invoice.html", TemplateMode.HTML),
            new Context(
                Locale.ENGLISH,
                Map.of(
                    "invoice", Paper.of(invoice),
                    "shop", OurShop.NAME,
                    "logo", logo,
                    "signature", Typed.inside("image/jpeg", invoice.signature()))));
    var problems = new ArrayList<Diagnostic>();
    var file = new ByteArrayOutputStream();
    var builder =
        new PdfRendererBuilder()
            .withHtmlContent(page, null)
            // Read aloud, it names its headings, its table and what stands on it as a picture.
            .usePdfUaAccessibility(true)
            .withProducer(OurShop.NAME)
            // Every picture is inside the page. Nothing is ever fetched, whatever somebody typed into a name.
            .useExternalResourceAccessControl(
                (address, type) -> address.startsWith("data:image/"),
                ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI)
            .withDiagnosticConsumer(problems::add)
            .toStream(file);
    use(builder, Fonts.TEXT, "Inter", 400);
    use(builder, Fonts.STRONG, "Inter", 600);
    use(builder, Fonts.NAME, "Space Grotesk", 700);
    try (PdfBoxRenderer renderer = builder.buildPdfRenderer()) {
      renderer.layout();
      renderer.createPDFWithoutClosing();
      refuse(problems);
      PDDocument pdf = renderer.getPdfDocument();
      always(pdf, invoice);
      pdf.save(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return file.toByteArray();
  }

  private static void use(PdfRendererBuilder builder, String font, String family, int weight) {
    builder.useFont(() -> Fonts.file(font), family, weight, FontStyle.NORMAL, true);
  }

  /** The library only warns when it leaves something out. */
  private static void refuse(List<Diagnostic> problems) {
    List<String> serious =
        problems.stream()
            .filter(problem -> problem.getLevel().intValue() >= Level.WARNING.intValue())
            // Without its message, which may hold somebody's name.
            .map(problem -> String.valueOf(problem.getLogMessageId()))
            .distinct()
            .toList();
    if (!serious.isEmpty()) {
      throw new IllegalStateException("the PDF of an invoice is not whole: " + serious);
    }
  }

  /** A PDF says when it was made and has an id, both from the clock. These come from the invoice. */
  private static void always(PDDocument pdf, PrintedInvoice invoice) {
    var issued = new GregorianCalendar(TimeZone.getTimeZone(FinancialYear.INDIA));
    issued.setTimeInMillis(invoice.issuedAt().toEpochMilli());
    pdf.getDocumentInformation().setCreationDate(issued);
    pdf.getDocumentInformation().setModificationDate(issued);
    pdf.setDocumentId(invoice.issuedAt().toEpochMilli());
  }
}
