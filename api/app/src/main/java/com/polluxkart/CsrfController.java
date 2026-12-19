package com.polluxkart;

import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Where the website gets the token cookie that every change must repeat, see SecurityConfiguration. */
@RestController
class CsrfController {

  @GetMapping("/api/v1/csrf")
  ResponseEntity<Void> csrf(CsrfToken token) {
    // Spring Security makes the token, and sets the cookie, only when somebody reads it.
    token.getToken();
    return ResponseEntity.noContent().build();
  }
}
