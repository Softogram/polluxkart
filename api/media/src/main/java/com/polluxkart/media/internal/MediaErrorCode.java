package com.polluxkart.media.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Only admins meet these. */
public enum MediaErrorCode implements ErrorCode {
  PICTURE_UNREADABLE(ErrorCategory.INVALID_ARGUMENT, "The file is no picture that we can read"),
  PICTURE_WRONG_SIZE(ErrorCategory.INVALID_ARGUMENT, "The picture is too small or too large"),
  PICTURE_STORE_UNAVAILABLE(ErrorCategory.UNAVAILABLE, "The picture could not be stored");

  private final ErrorCategory category;
  private final String title;

  MediaErrorCode(ErrorCategory category, String title) {
    this.category = category;
    this.title = title;
  }

  @Override
  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }

  @Override
  public ErrorCategory category() {
    return category;
  }

  @Override
  public String title() {
    return title;
  }
}
