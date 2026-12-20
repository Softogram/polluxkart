package com.polluxkart.identity.internal.web;

import com.polluxkart.identity.internal.GoogleSignIn;
import com.polluxkart.identity.internal.google.Google;
import com.polluxkart.identity.internal.google.Google.Question;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

/** The browser itself opens these two, and not a script of ours. So each answer leads to a page. */
@RestController
class GoogleController {

  private static final Logger LOG = LoggerFactory.getLogger(GoogleController.class);

  private static final String VISIT = "__Host-pk_google";
  private static final Duration BACK_WITHIN = Duration.ofMinutes(10);

  /**
   * A page of ours, as it stands in an address. A second slash at the start would lead to another website,
   * and so would the characters that a browser leaves out or turns into a slash.
   */
  private static final Pattern PAGE_OF_OURS =
      Pattern.compile("/([\\w.~%!$&'()*+:@=?#-][\\w.~%!$&'()*+:@=?#/-]{0,999})?");

  private final Google google;
  private final GoogleSignIn signIn;
  private final SessionCookies cookies;

  GoogleController(Google google, GoogleSignIn signIn, SessionCookies cookies) {
    this.google = google;
    this.signIn = signIn;
    this.cookies = cookies;
  }

  @GetMapping("/api/v1/auth/google/start")
  @ResponseStatus(HttpStatus.FOUND)
  void startGoogleSignIn(
      @RequestParam(required = false) @Nullable String next,
      HttpServletRequest request,
      HttpServletResponse response) {
    var departure = google.departure(request);
    remember(response, new Visit(departure.question(), pageOfOurs(next)).written(), BACK_WITHIN);
    leadTo(response, departure.page().toString());
  }

  /** Without a code when the shopper changed their mind at Google. */
  @GetMapping(Google.CALLBACK)
  @ResponseStatus(HttpStatus.FOUND)
  void finishGoogleSignIn(
      @RequestParam(required = false) @Nullable String state,
      @RequestParam(required = false) @Nullable String code,
      HttpServletRequest request,
      HttpServletResponse response) {
    Visit visit = Visit.of(request).orElse(null);
    remember(response, "", Duration.ZERO);
    if (visit == null || state == null) {
      leadTo(response, "/login?problem=google_failed");
      return;
    }
    String signInPage = "/login?next=" + URLEncoder.encode(visit.next(), StandardCharsets.UTF_8);
    if (code == null) {
      leadTo(response, signInPage);
      return;
    }
    try {
      UserId user =
          signIn.finish(visit.question(), request.getRequestURL().toString(), state, code);
      cookies.signIn(user, request, response);
      leadTo(response, visit.next());
    } catch (ServiceException e) {
      LOG.atInfo()
          .addKeyValue("event", "google_sign_in_refused")
          .addKeyValue("code", e.errorCode().code())
          .log(e.getMessage());
      leadTo(response, signInPage + "&problem=" + e.errorCode().code());
    }
  }

  /** What the browser was about when it left for Google. It stays in a cookie until it is back. */
  private record Visit(Question question, String next) {

    static Optional<Visit> of(HttpServletRequest request) {
      var cookie = WebUtils.getCookie(request, VISIT);
      String[] parts = cookie == null ? new String[0] : cookie.getValue().split("\\.", 4);
      if (parts.length < 4 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
        return Optional.empty();
      }
      return Optional.of(
          new Visit(new Question(parts[0], parts[1], parts[2]), pageOfOurs(parts[3])));
    }

    /** Neither the secrets nor the page contain anything that a cookie cannot hold. */
    String written() {
      return String.join(".", question.state(), question.nonce(), question.verifier(), next);
    }
  }

  private static String pageOfOurs(@Nullable String next) {
    return next != null && PAGE_OF_OURS.matcher(next).matches() ? next : "/";
  }

  private static void leadTo(HttpServletResponse response, String page) {
    response.setHeader(HttpHeaders.LOCATION, page);
  }

  private static void remember(HttpServletResponse response, String visit, Duration keep) {
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        ResponseCookie.from(VISIT, visit)
            .httpOnly(true)
            .secure(true)
            // The browser comes from Google's page, and "Strict" would keep the cookie back.
            .sameSite("Lax")
            .path("/")
            .maxAge(keep)
            .build()
            .toString());
  }
}
