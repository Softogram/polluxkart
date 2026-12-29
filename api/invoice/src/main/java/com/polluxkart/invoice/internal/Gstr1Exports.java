package com.polluxkart.invoice.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.invoice.internal.gstr1.Challan;
import com.polluxkart.invoice.internal.gstr1.Document;
import com.polluxkart.invoice.internal.gstr1.Gstr1Files;
import com.polluxkart.invoice.internal.gstr1.Period;
import com.polluxkart.invoice.internal.persistence.Gstr1Book;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hands out what the shop's accountant needs for GSTR-1, the regular return in which a shop tells the tax office what
 * it sold (#158). It files nothing, and it changes no invoice.
 */
@Service
public class Gstr1Exports {

  private final Gstr1Book book;
  private final Gstr1Settings settings;
  private final InvoiceLog log;
  private final Clock clock;
  private final TransactionTemplate transaction;

  /** Reads everything of a period as it stood at one moment, also while an order is being shipped (#158, #434). */
  private final TransactionTemplate reading;

  Gstr1Exports(
      Gstr1Book book,
      Gstr1Settings settings,
      InvoiceLog log,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.settings = settings;
    this.log = log;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
    this.reading = new TransactionTemplate(transactions);
    reading.setReadOnly(true);
    // Each query of the transaction sees the database as the first one saw it.
    reading.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
  }

  /** @param name such as gstr-1-2026-12.zip, which names no person */
  public record File(String name, byte[] zip) {}

  private record Issued(List<Document> documents, List<Challan> challans) {}

  /**
   * Every invoice, credit note and delivery challan of the period, as files for the accountant. A period that is not
   * over yet is allowed, and its files say so. Who asked for which period is written down once the files are there.
   *
   * @throws IllegalStateException when the tables do not add up to the documents. Then there is no file and no entry
   */
  public File export(UserId admin, Period period) {
    Issued issued =
        Objects.requireNonNull(reading.execute(status -> new Issued(book.issuedIn(period), book.challansIn(period))));
    byte[] zip =
        Gstr1Files.zipped(period, issued.documents(), issued.challans(), settings.largeSaleAbove(), clock.instant());
    transaction.executeWithoutResult(
        status ->
            log.write(
                admin,
                AuditedAction.GSTR1_EXPORTED,
                List.of(new Change(AuditedField.EXPORTED_PERIOD, null, period.inShort()))));
    return new File("gstr-1-" + period.inShort().replace(' ', '-') + ".zip", zip);
  }
}
