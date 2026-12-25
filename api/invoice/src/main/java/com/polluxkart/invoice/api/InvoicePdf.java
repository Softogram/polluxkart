package com.polluxkart.invoice.api;

/**
 * The PDF of an invoice, or of a credit note. It holds somebody's name and address, so it goes to its buyer and to admins only.
 *
 * @param fileName such as invoice-PK-26-27-000123.pdf or credit-note-CN-26-27-000012.pdf, which names no person
 * @param base64 the file, written in letters and digits, because a call between services holds no bytes
 */
public record InvoicePdf(String fileName, String base64) {

  /** Nobody's home belongs into a log. */
  @Override
  public String toString() {
    return "[" + fileName + "]";
  }
}
