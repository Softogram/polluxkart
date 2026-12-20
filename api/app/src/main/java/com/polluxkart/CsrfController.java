package com.polluxkart;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Where the website gets the token that every change must repeat, see SecurityConfiguration. */
@RestController
class CsrfController {

  @GetMapping("/api/v1/csrf")
  View csrf(CsrfToken token) {
    // Spring Security makes the token, and sets its cookie, only when somebody reads it.
    return new View(token.getToken());
  }

  /** @param token what the cookie holds too, but Safari shows a new cookie a moment after the answer */
  record View(String token) {}
}
