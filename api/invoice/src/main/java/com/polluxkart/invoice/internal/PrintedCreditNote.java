package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.CreditNoteReason;
import java.time.Instant;
import java.util.UUID;

/**
 * An issued credit note with everything that its PDF says, read back from its own copies and from its invoice (#388).
 *
 * @param invoice the invoice that it takes back, with its seller, its buyer and its signature. The lines and the sums in
 *     it are the credit note's own, which the database compared with those of the invoice when it was issued
 */
public record PrintedCreditNote(
    UUID id, String number, Instant issuedAt, CreditNoteReason reason, PrintedInvoice invoice) {}
