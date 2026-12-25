package com.polluxkart;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What the website says about an error of its own (#178). Every field has a form that no email address, sentence or
 * phone number fits, so a mistake on the website cannot bring personal data in here.
 *
 * @param where the visitor's browser, or the server of the website
 * @param name the kind of error, such as TypeError
 * @param code what we call it ourselves, or the number that React gives it, such as react-418
 * @param page the page, without what is behind the names of its folders, such as /orders
 * @param reference the number that the page shows to the shopper
 * @param frames where it happened, the nearest call first
 */
record WebsiteError(
    @NotNull Where where,
    @NotNull @Pattern(regexp = "[A-Z][A-Za-z]{2,59}") String name,
    @Nullable @Pattern(regexp = "[a-z][a-z_]{0,59}(-[0-9]{1,4})?") String code,
    @NotNull @Pattern(regexp = WebsiteError.PAGE) String page,
    @Nullable @Pattern(regexp = WebsiteError.REFERENCE) String reference,
    @NotNull @Size(max = 30) List<@NotNull @Valid Frame> frames) {

  static final String PAGE = "/[a-z()\\[\\]/_-]{0,149}";

  static final String REFERENCE = "[0-9]{1,12}(@E[0-9]{1,5})?";

  enum Where {
    BROWSER,
    SERVER
  }

  /**
   * One line of the stack trace.
   *
   * @param file the path of a file of our code, such as /_next/static/chunks/abc.js
   */
  record Frame(
      @NotNull @Pattern(regexp = "[A-Za-z0-9_.$<>]{1,100}") String function,
      @NotNull @Pattern(regexp = "[A-Za-z0-9_./@+()\\[\\]~-]{1,250}\\.[a-z]{2,3}") String file,
      @Min(1) @Max(10_000_000) int line,
      @Min(1) @Max(10_000_000) int column) {}
}
