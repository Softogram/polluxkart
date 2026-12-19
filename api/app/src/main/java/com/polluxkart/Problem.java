package com.polluxkart;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * The body of every error, in the standard shape called Problem Details (RFC 9457). There is no free text
 * in it, because that is where internal messages leak out.
 *
 * @param type a fixed address that names the problem. Nobody has to open it
 * @param title the same short English text every time, for people reading logs
 * @param code what the website decides by
 * @param requestId leads to the log lines of this request
 * @param errors the fields that are wrong, and absent when the problem is something else
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
record Problem(
    String type, String title, int status, String code, String requestId, List<Field> errors) {

  /**
   * @param field the path the client sent, such as {@code items[0].quantity}
   * @param code what is wrong with it, such as {@code required}
   */
  record Field(String field, String code) {}
}
