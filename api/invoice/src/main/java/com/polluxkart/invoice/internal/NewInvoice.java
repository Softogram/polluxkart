package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.IssueInvoice;
import java.time.Instant;

/**
 * An invoice that is about to be saved.
 *
 * @param running the place of the number in its year
 * @param seller the shop at this moment. Its state is that of {@code asked}
 * @param signature the SHA-256 of the picture that it carries
 */
public record NewInvoice(
    String number,
    FinancialYear year,
    long running,
    Instant issuedAt,
    TaxSettings.Details seller,
    String signature,
    IssueInvoice asked) {}
