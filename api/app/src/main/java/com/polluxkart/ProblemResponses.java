package com.polluxkart;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import com.polluxkart.shared.OurShop;
import com.polluxkart.shared.ServiceException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.databind.json.JsonMapper;

/**
 * The only place that builds an error body, so that every error looks the same. It also writes the one
 * log line that belongs to it, so the request id a shopper sees always leads somewhere.
 */
@Component
class ProblemResponses {

  private static final Logger LOG = LoggerFactory.getLogger(ProblemResponses.class);
  private static final String LOGGED = ProblemResponses.class.getName() + ".logged";
  /** The same on every copy of the shop, because it names a kind of problem and not a page. */
  private static final String TYPE = OurShop.ADDRESS + "/problems/";

  private final JsonMapper json;

  ProblemResponses(JsonMapper json) {
    this.json = json;
  }

  /** The {@code cause} is for our logs only, and may be null when nobody knows it. */
  Problem answer(
      HttpServletRequest request, ErrorCode error, List<Problem.Field> fields, Throwable cause) {
    log(request, error, cause);
    return new Problem(
        TYPE + error.code(),
        error.title(),
        statusOf(error).value(),
        error.code(),
        MDC.get(RequestIdFilter.REQUEST_ID),
        fields);
  }

  /** For code that runs outside the controllers, such as a filter. */
  void write(
      HttpServletRequest request, HttpServletResponse response, ErrorCode error, Throwable cause)
      throws IOException {
    byte[] body = json.writeValueAsBytes(answer(request, error, List.of(), cause));
    response.setStatus(statusOf(error).value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.getOutputStream().write(body);
  }

  /** For the many refusals of one flood, which is in the log already. */
  static void leaveNoLine(HttpServletRequest request) {
    request.setAttribute(LOGGED, true);
  }

  private static void log(HttpServletRequest request, ErrorCode error, Throwable cause) {
    if (request.getAttribute(LOGGED) != null) {
      // The web server adds its error page to some answers, such as when the caller broke off.
      return;
    }
    leaveNoLine(request);
    boolean ours = statusOf(error).is5xxServerError();
    var line =
        (ours ? LOG.atError().setCause(cause) : LOG.atInfo())
            .addKeyValue("event", ours ? "request_failed" : "request_refused")
            .addKeyValue("code", error.code())
            .addKeyValue("method", request.getMethod())
            // The pattern, such as /orders/{id}. A real address can hold an email or a token.
            .addKeyValue(
                "route", request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
    if (!ours && cause instanceof ServiceException) {
      line = line.addKeyValue("reason", cause.getMessage());
    }
    line.log(ours ? "request failed" : "request refused");
  }

  static HttpStatus statusOf(ErrorCode error) {
    return switch (error) {
      // HTTP has its own status for these. gRPC, which the categories also serve, does not.
      case CommonErrorCode.METHOD_NOT_ALLOWED -> HttpStatus.METHOD_NOT_ALLOWED;
      case CommonErrorCode.NOT_ACCEPTABLE -> HttpStatus.NOT_ACCEPTABLE;
      case CommonErrorCode.PAYLOAD_TOO_LARGE -> HttpStatus.CONTENT_TOO_LARGE;
      case CommonErrorCode.UNSUPPORTED_MEDIA_TYPE -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
      default -> statusOf(error.category());
    };
  }

  private static HttpStatus statusOf(ErrorCategory category) {
    return switch (category) {
      case INVALID_ARGUMENT -> HttpStatus.BAD_REQUEST;
      case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
      case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
      case NOT_FOUND -> HttpStatus.NOT_FOUND;
      case ALREADY_EXISTS, FAILED_PRECONDITION, CONFLICT -> HttpStatus.CONFLICT;
      case RESOURCE_EXHAUSTED -> HttpStatus.TOO_MANY_REQUESTS;
      case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
      case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
    };
  }

  /** The code for an error that arrives as a bare HTTP status. */
  static CommonErrorCode codeFor(int status) {
    return switch (status) {
      case 401 -> CommonErrorCode.UNAUTHENTICATED;
      case 403 -> CommonErrorCode.FORBIDDEN;
      case 404 -> CommonErrorCode.NOT_FOUND;
      case 405 -> CommonErrorCode.METHOD_NOT_ALLOWED;
      case 406 -> CommonErrorCode.NOT_ACCEPTABLE;
      case 413 -> CommonErrorCode.PAYLOAD_TOO_LARGE;
      case 415 -> CommonErrorCode.UNSUPPORTED_MEDIA_TYPE;
      case 429 -> CommonErrorCode.RATE_LIMITED;
      case 503 -> CommonErrorCode.SERVICE_UNAVAILABLE;
      default ->
          status < 500 ? CommonErrorCode.VALIDATION_FAILED : CommonErrorCode.INTERNAL_ERROR;
    };
  }
}
