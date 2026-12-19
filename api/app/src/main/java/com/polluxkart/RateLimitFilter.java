package com.polluxkart;

import com.polluxkart.shared.Limit;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.tomcat.autoconfigure.TomcatServerProperties;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Stops a flood before it costs a database lookup. */
@Component
@ConditionalOnWebApplication
@Order(Ordered.HIGHEST_PRECEDENCE + 40)
class RateLimitFilter extends OncePerRequestFilter {

  /** The name under which a request carries its connection, for limits that only a service knows. */
  static final String CONNECTION = RateLimitFilter.class.getName() + ".connection";

  /** A flood must not go on in our log, where it would also hide everything else. */
  private static final Limit LOG_LINES = new Limit("refusals_logged", 1, Duration.ofMinutes(1));

  private final InMemoryRateLimiter limiter;
  private final ProblemResponses problems;
  private final Limit requests;
  private final Pattern ourServers;

  RateLimitFilter(
      InMemoryRateLimiter limiter,
      ProblemResponses problems,
      LimitSettings settings,
      TomcatServerProperties server) {
    this.limiter = limiter;
    this.problems = problems;
    this.requests = new Limit("requests", settings.requestsPerMinute(), Duration.ofMinutes(1));
    this.ourServers = Pattern.compile(server.getRemoteip().getInternalProxies());
  }

  /**
   * The website also asks for itself, to build a page that everyone gets, and must never be refused. For a
   * visitor, our proxy passes on the visitor's own address.
   */
  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return ourServers.matcher(request.getRemoteAddr()).matches();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String connection = connectionOf(request.getRemoteAddr());
    request.setAttribute(CONNECTION, connection);
    Duration wait = limiter.waitFor(requests, connection);
    if (!wait.isPositive()) {
      chain.doFilter(request, response);
      return;
    }
    if (limiter.waitFor(LOG_LINES, connection).isPositive()) {
      ProblemResponses.leaveNoLine(request);
    }
    response.setHeader(HttpHeaders.RETRY_AFTER, TooManyAttempts.seconds(wait));
    // The one thing that tells an attacker from a busy office, see "What may be written in the logs".
    try (var client = MDC.putCloseable("client", connection)) {
      problems.write(request, response, CommonErrorCode.RATE_LIMITED, null);
    }
  }

  /**
   * An IPv6 connection gets at least a whole block of addresses, told apart by the first half. Counted one
   * by one, it could use a new address for every request.
   */
  private static String connectionOf(String address) {
    try {
      return InetAddress.ofLiteral(address) instanceof Inet6Address v6
          ? HexFormat.ofDelimiter(":").formatHex(Arrays.copyOf(v6.getAddress(), 8)) + "::/64"
          : address;
    } catch (IllegalArgumentException e) {
      // Our proxy always passes on a real address. Whatever this is, it is counted as one.
      return "unreadable";
    }
  }
}
