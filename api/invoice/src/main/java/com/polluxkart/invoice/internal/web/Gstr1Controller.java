package com.polluxkart.invoice.internal.web;

import com.polluxkart.invoice.internal.Gstr1Exports;
import com.polluxkart.invoice.internal.gstr1.Period;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.YearMonth;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The numbers of a month or a quarter for the shop's accountant, who files the return GSTR-1 with them (#158). */
@RestController
class Gstr1Controller {

  private final Gstr1Exports exports;

  Gstr1Controller(Gstr1Exports exports) {
    this.exports = exports;
  }

  /**
   * Every invoice and credit note issued in the period, summed for the tables of GSTR-1, as CSV files in one ZIP. It
   * names no buyer. It is a POST because each export is written into the history of changes.
   */
  @PostMapping(path = "/api/v1/admin/invoices/gstr-1", produces = "application/zip")
  ResponseEntity<byte[]> exportGstr1(@AuthenticationPrincipal UserId admin, @Valid @RequestBody Asked asked) {
    Gstr1Exports.File file = exports.export(admin, Period.of(YearMonth.parse(asked.month()), asked.span()));
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(file.name()).build().toString())
        .body(file.zip());
  }

  /**
   * @param month such as 2026-12. For a quarter, any month in it
   * @param span the month alone, or the quarter around it: January to March, April to June, July to September, or
   *     October to December
   */
  record Asked(
      @NotNull @Pattern(regexp = "20[0-9]{2}-(0[1-9]|1[0-2])") String month, @NotNull Period.Span span) {}
}
