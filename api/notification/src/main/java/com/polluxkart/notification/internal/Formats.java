package com.polluxkart.notification.internal;

import com.polluxkart.notification.api.EmailedOrder;
import com.polluxkart.shared.Money;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Writes values the way an email needs them. It is public because the templates call it. */
public final class Formats {

  private static final DateTimeFormatter MOMENT =
      DateTimeFormatter.ofPattern("d MMMM uuuu, h:mm a", Locale.ENGLISH)
          .withZone(ZoneId.of("Asia/Kolkata"));

  private final String shop;

  Formats(String shop) {
    this.shop = shop;
  }

  /** The whole address of a page of ours, such as {@code /login}. */
  public String link(String page) {
    return shop + page;
  }

  /** 21 December 2026, 3:30 PM, which is the time in India. */
  public String moment(Instant moment) {
    return MOMENT.format(moment);
  }

  /**
   * An amount as the website writes it ({@code formatPaise}): ₹29,999, and ₹1,29,999.50 when there are paise, with
   * the Indian grouping of lakhs and crores.
   */
  public String money(Money amount) {
    long rupees = amount.paise() / 100;
    long paise = amount.paise() % 100;
    String digits = Long.toString(rupees);
    var grouped = new StringBuilder();
    // The last three digits stand together, and every two before them.
    int head = digits.length() - 3;
    if (head > 0) {
      int first = head % 2 == 0 ? 2 : 1;
      grouped.append(digits, 0, first);
      for (int at = first; at < head; at += 2) {
        grouped.append(',').append(digits, at, at + 2);
      }
      grouped.append(',').append(digits, head, digits.length());
    } else {
      grouped.append(digits);
    }
    return "₹" + grouped + (paise == 0 ? "" : ".%02d".formatted(paise));
  }

  /** The GST that the total holds, as the checkout says it ({@code gstNote}). */
  public String gst(EmailedOrder order) {
    return order.withinState()
        ? "Inclusive of GST: CGST " + money(order.cgst()) + " and SGST " + money(order.sgst()) + "."
        : "Inclusive of GST: IGST " + money(order.igst()) + ".";
  }

  /** "Free", or the fee. */
  public String delivery(EmailedOrder order) {
    return order.deliveryFee().paise() == 0 ? "Free" : money(order.deliveryFee());
  }

  /** Days as the checkout promises them ({@code daysOf}): "1 day", "3 days" or "2 to 4 days". */
  public String days(int fewest, int most) {
    if (fewest == most) {
      return fewest == 1 ? "1 day" : fewest + " days";
    }
    return fewest + " to " + most + " days";
  }

  /** "1 item" or "3 items", as the website counts them ({@code itemsIn}). */
  public String items(int units) {
    return units == 1 ? "1 item" : units + " items";
  }

  /** 98765 43210 is easier to read than the ten digits of an Indian mobile in a row, as on the website. */
  public String phone(String phone) {
    return phone.substring(0, 5) + " " + phone.substring(5);
  }
}
