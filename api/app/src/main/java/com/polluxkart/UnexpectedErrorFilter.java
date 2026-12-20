package com.polluxkart;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Catches what goes wrong in the other filters, which {@link ApiExceptionHandler} never sees. Left to the
 * web server, the failure would be logged after the request id is gone.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10) // straight after RequestIdFilter
class UnexpectedErrorFilter extends OncePerRequestFilter {

  private final ProblemResponses problems;

  UnexpectedErrorFilter(ProblemResponses problems) {
    this.problems = problems;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    try {
      chain.doFilter(request, response);
    } catch (ServletException | IOException | RuntimeException e) {
      if (response.isCommitted()) {
        // Part of the answer is already on its way, so all that is left is to break the connection off.
        throw e;
      }
      response.resetBuffer();
      // Who is signed in is the first thing that we ask the database.
      var code =
          e instanceof DataAccessResourceFailureException
              ? CommonErrorCode.SERVICE_UNAVAILABLE
              : CommonErrorCode.INTERNAL_ERROR;
      problems.write(request, response, code, e);
    }
  }
}
