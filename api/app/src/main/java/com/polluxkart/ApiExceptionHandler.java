package com.polluxkart;

import com.polluxkart.shared.ErrorCode;
import com.polluxkart.shared.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns whatever a controller throws into one kind of answer. It is also the one place that logs a
 * failure of ours, so no other code logs an exception that it throws on.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

  private final ProblemResponses problems;

  ApiExceptionHandler(ProblemResponses problems) {
    this.problems = problems;
  }

  @ExceptionHandler
  ResponseEntity<Object> refusedByAService(ServiceException e) {
    return answer(e.errorCode(), e, new HttpHeaders());
  }

  /** Two people changed the same row, and this one came second. */
  @ExceptionHandler
  ResponseEntity<Object> changedMeanwhile(ConcurrencyFailureException e) {
    return answer(CommonErrorCode.CONCURRENT_UPDATE, e, new HttpHeaders());
  }

  @ExceptionHandler({
    DataAccessResourceFailureException.class,
    CannotCreateTransactionException.class
  })
  ResponseEntity<Object> databaseDown(Exception e) {
    return answer(CommonErrorCode.SERVICE_UNAVAILABLE, e, new HttpHeaders());
  }

  @ExceptionHandler
  ResponseEntity<Object> unexpected(Exception e) {
    return answer(CommonErrorCode.INTERNAL_ERROR, e, new HttpHeaders());
  }

  /** Errors that Spring itself finds, such as a wrong method or a missing field, arrive here. */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    ErrorCode code =
        e instanceof HttpMessageNotReadableException
            ? CommonErrorCode.MALFORMED_BODY
            : ProblemResponses.codeFor(status.value());
    return answer(code, e, headers);
  }

  private ResponseEntity<Object> answer(ErrorCode code, Exception e, HttpHeaders headers) {
    HttpStatus status = ProblemResponses.statusOf(code);
    if (status.is5xxServerError()) {
      LOG.error("failed with {}", code.code(), e);
    } else if (e instanceof ServiceException) {
      LOG.info("refused with {}: {}", code.code(), e.getMessage());
    }
    return ResponseEntity.status(status)
        .headers(headers)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problems.of(code, FieldProblems.in(e)));
  }
}
