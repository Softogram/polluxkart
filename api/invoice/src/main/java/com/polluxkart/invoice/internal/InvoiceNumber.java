package com.polluxkart.invoice.internal;

import com.polluxkart.shared.ServiceException;

/** Writes the number of an invoice, such as PK/26-27/000123, or of a credit note, such as CN/26-27/000012. */
final class InvoiceNumber {

  /** GST Rule 46 allows no more on an invoice, and Rule 53 no more on a credit note. */
  private static final int MAX_SIGNS = 16;

  private InvoiceNumber() {}

  /**
   * @param running counts the invoices, or the credit notes, of the year from 1. It has six digits, and more once it
   *     needs them
   * @throws ServiceException {@code invoice_numbers_used_up} when the number would be longer than GST allows, which
   *     with a prefix of three signs is so from the millionth invoice of a year on
   */
  static String of(String prefix, FinancialYear year, long running) {
    String number = "%s/%s/%06d".formatted(prefix, year.inShort(), running);
    if (number.length() > MAX_SIGNS) {
      throw new ServiceException(InvoiceErrorCode.INVOICE_NUMBERS_USED_UP, number + " has more than 16 signs");
    }
    return number;
  }
}
