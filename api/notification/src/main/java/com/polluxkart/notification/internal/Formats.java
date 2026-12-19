package com.polluxkart.notification.internal;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Writes values the way shoppers in India read them. It is public because the templates call it. */
public final class Formats {

  private static final DateTimeFormatter MOMENT =
      DateTimeFormatter.ofPattern("d MMMM uuuu, h:mm a", Locale.ENGLISH)
          .withZone(ZoneId.of("Asia/Kolkata"));

  Formats() {}

  /** 21 December 2026, 3:30 PM */
  public String moment(Instant moment) {
    return MOMENT.format(moment);
  }
}
