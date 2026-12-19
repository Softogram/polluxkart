package com.polluxkart;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request an id, which is sent back with the answer and written on every log line of that
 * request. It runs before everything else, so that a request refused early has one too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestIdFilter extends OncePerRequestFilter {

  /** The name on log lines and in error bodies. */
  static final String REQUEST_ID = "requestId";

  private static final String HEADER = "X-Request-Id";

  /** Nothing in here can end a log line or open a new field in it. */
  private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9-]{8,64}");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String id = idOf(request);
    request.setAttribute(REQUEST_ID, id);
    response.setHeader(HEADER, id);
    MDC.put(REQUEST_ID, id);
    try {
      chain.doFilter(request, response);
    } finally {
      // The thread may serve someone else next.
      MDC.remove(REQUEST_ID);
    }
  }

  /** The web server sends a request through here a second time to show its error page. */
  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  private static String idOf(HttpServletRequest request) {
    if (request.getAttribute(REQUEST_ID) instanceof String earlier) {
      return earlier;
    }
    String sent = request.getHeader(HEADER);
    return sent != null && SAFE.matcher(sent).matches() ? sent : UUID.randomUUID().toString();
  }
}
