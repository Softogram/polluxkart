package com.polluxkart;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** The only place that builds an error body, so that every error looks the same. */
@Component
class ProblemResponses {

  private static final String TYPE = "https://polluxkart.com/problems/";

  private final JsonMapper json;

  ProblemResponses(JsonMapper json) {
    this.json = json;
  }

  Problem of(ErrorCode error, List<Problem.Field> fields) {
    return new Problem(
        TYPE + error.code(),
        error.title(),
        statusOf(error).value(),
        error.code(),
        MDC.get("requestId"),
        fields);
  }

  /** For code that runs outside the controllers, such as a filter. */
  void write(HttpServletResponse response, ErrorCode error) throws IOException {
    response.setStatus(statusOf(error).value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.getOutputStream().write(json.writeValueAsBytes(of(error, List.of())));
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
