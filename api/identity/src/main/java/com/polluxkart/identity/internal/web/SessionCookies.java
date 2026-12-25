package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.api.BrowserName;
import com.polluxkart.identity.api.SessionToken;
import com.polluxkart.identity.internal.Sessions;
import com.polluxkart.shared.UserId;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

/** Starts and ends the session of the browser that is asking. */
@Component
class SessionCookies {

  private final Sessions sessions;

  SessionCookies(Sessions sessions) {
    this.sessions = sessions;
  }

  void signIn(UserId user, HttpServletRequest request, HttpServletResponse response) {
    signIn(user, false, request, response);
  }

  /** For an admin, once the code was right. */
  void signInWithCode(UserId admin, HttpServletRequest request, HttpServletResponse response) {
    signIn(admin, true, request, response);
  }

  /** Always with a new secret. One that somebody else may have put into this browser is worth nothing. */
  private void signIn(
      UserId user, boolean codeEntered, HttpServletRequest request, HttpServletResponse response) {
    endOf(request);
    BrowserName browser = BrowserName.in(request.getHeader(HttpHeaders.USER_AGENT));
    String name = browser == null ? null : browser.value();
    set(response, sessions.start(user, name, codeEntered).value(), Sessions.AT_MOST);
  }

  void signOut(HttpServletRequest request, HttpServletResponse response) {
    endOf(request);
    set(response, "", Duration.ZERO);
  }

  /** Of somebody who is signed in, so it is always there. */
  SessionToken current(HttpServletRequest request) {
    return new SessionToken(WebUtils.getCookie(request, SessionToken.COOKIE).getValue());
  }

  private void endOf(HttpServletRequest request) {
    Cookie cookie = WebUtils.getCookie(request, SessionToken.COOKIE);
    if (cookie != null && !cookie.getValue().isBlank()) {
      sessions.end(new SessionToken(cookie.getValue()));
    }
  }

  private static void set(HttpServletResponse response, String value, Duration keep) {
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        ResponseCookie.from(SessionToken.COOKIE, value)
            // No script can read it, not even ours.
            .httpOnly(true)
            .secure(true)
            .sameSite("Lax")
            .path("/")
            .maxAge(keep)
            .build()
            .toString());
  }
}
