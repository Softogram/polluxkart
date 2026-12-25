package com.polluxkart.invoice.internal;

import com.polluxkart.invoice.api.IssueInvoice;
import java.time.Instant;
import java.util.UUID;

/**
 * An issued invoice with everything that its PDF says, read back from its own copies (#156). So what changed since in
 * the settings, the catalog or the order is not on it.
 *
 * @param seller the shop at that moment. Its state is that of {@code asked}
 * @param signature the picture that this invoice carries, a JPEG
 */
public record PrintedInvoice(
    UUID id, String number, Instant issuedAt, TaxSettings.Details seller, byte[] signature, IssueInvoice asked) {}
