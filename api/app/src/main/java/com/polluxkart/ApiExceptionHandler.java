package com.polluxkart;

import com.polluxkart.shared.ErrorCode;
import com.polluxkart.shared.ServiceException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns whatever a controller throws into one kind of answer, which also logs it. No other code logs an
 * exception that it throws on.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  private final ProblemResponses problems;

  ApiExceptionHandler(ProblemResponses problems) {
    this.problems = problems;
  }

  @ExceptionHandler
  ResponseEntity<Object> refusedByAService(ServiceException e) {
    return answer(e.errorCode(), e, new HttpHeaders());
  }

  @ExceptionHandler
  ResponseEntity<Object> tooOften(TooManyAttempts e) {
    return answer(e.errorCode(), e, e.headers());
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

  /**
   * The database lets nothing be written for a deleted account (#167). Only a request that began before the deletion
   * gets here, and it hears what every later one hears.
   */
  @ExceptionHandler
  ResponseEntity<Object> refusedByTheDatabase(DataIntegrityViolationException e) {
    boolean accountIsGone =
        String.valueOf(e.getMostSpecificCause().getMessage()).contains("(users_deleted_is_final)");
    return answer(
        accountIsGone ? CommonErrorCode.UNAUTHENTICATED : CommonErrorCode.INTERNAL_ERROR, e, new HttpHeaders());
  }

  /** Who is calling decides between "sign in first" and "not allowed", and Spring Security knows who. */
  @ExceptionHandler
  void leftToSpringSecurity(AccessDeniedException e) {
    throw e;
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
    var now = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
    Problem problem = problems.answer(now.getRequest(), code, FieldProblems.in(e), e);
    if (now.getResponse().isCommitted()) {
      // Part of the real answer is already on its way, and nothing can be put after it.
      return null;
    }
    return ResponseEntity.status(problem.status())
        .headers(headers)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }
}
