package com.polluxkart.invoice.internal.paper;

import com.openhtmltopdf.util.Diagnostic;
import com.openhtmltopdf.util.XRLogger;
import java.util.logging.Level;
import org.jspecify.annotations.Nullable;

/**
 * The log of the library that makes the PDFs. Its lines hold parts of the page, and so somebody's name, so none is
 * written. {@link InvoicePrinter} hears of every problem all the same, which it would not with the log switched off.
 */
final class Silent implements XRLogger {

  @Override
  public void log(String where, Level level, String message) {}

  @Override
  public void log(String where, Level level, String message, @Nullable Throwable cause) {}

  @Override
  public void setLevel(String where, Level level) {}

  @Override
  public boolean isLogLevelEnabled(Diagnostic problem) {
    return false;
  }
}
