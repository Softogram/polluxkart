package com.polluxkart;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** What can be wrong with one field of a request. The website has a sentence for each. */
enum FieldCode {
  REQUIRED,
  INVALID_LENGTH,
  INVALID_FORMAT,
  OUT_OF_RANGE,
  INVALID;

  @JsonValue
  String code() {
    return name().toLowerCase(Locale.ROOT);
  }
}
