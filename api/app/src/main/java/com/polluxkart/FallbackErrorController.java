package com.polluxkart;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Answers when some code only set an error status. It takes the place of Spring Boot's own error page,
 * which has another shape.
 */
@RestController
class FallbackErrorController implements ErrorController {

  private final ProblemResponses problems;

  FallbackErrorController(ProblemResponses problems) {
    this.problems = problems;
  }

  /** Somebody who opens this address directly brings no status, and finds nothing here. */
  @RequestMapping("/error")
  ResponseEntity<Problem> error(
      HttpServletRequest request,
      @RequestAttribute(name = RequestDispatcher.ERROR_STATUS_CODE, required = false)
          Integer status) {
    var code = status == null ? CommonErrorCode.NOT_FOUND : ProblemResponses.codeFor(status);
    return ResponseEntity.status(ProblemResponses.statusOf(code))
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problems.answer(request, code, List.of(), null));
  }
}
