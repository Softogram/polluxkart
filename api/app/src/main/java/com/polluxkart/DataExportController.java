package com.polluxkart;

import com.polluxkart.shared.UserId;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in shopper's copy of their own data, made now (#166). The address takes no id, so nobody reaches
 * another's. It is a POST because it writes a record, counts against the limit and sends an email, and another
 * website cannot send a POST with our token.
 */
@RestController
class DataExportController {

  private final DataExports exports;

  DataExportController(DataExports exports) {
    this.exports = exports;
  }

  @PostMapping("/api/v1/me/data-export")
  DataExport exportMyData(@AuthenticationPrincipal UserId user) {
    return exports.makeFor(user);
  }
}
