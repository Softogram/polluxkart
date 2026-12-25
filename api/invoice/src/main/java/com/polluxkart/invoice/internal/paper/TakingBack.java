package com.polluxkart.invoice.internal.paper;

import com.polluxkart.invoice.internal.PrintedCreditNote;

/**
 * What the PDF of a credit note says beyond the invoice that it takes back (#388), ready to be put in its place by
 * {@code credit-note.html}. It is public because the template reads it.
 *
 * @param reason in words that stand on the paper for ever. It says nothing about money given back, because an order in
 *     cash that came back was never paid
 */
public record TakingBack(String number, String issuedOn, String reason) {

  static TakingBack of(PrintedCreditNote note) {
    return new TakingBack(
        note.number(),
        Paper.day(note.issuedAt()),
        switch (note.reason()) {
          case SENT_BACK -> "The parcel came back undelivered";
          case RETURNED -> "Goods returned by the buyer";
        });
  }
}
