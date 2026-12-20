package com.polluxkart.notification.internal;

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
}
