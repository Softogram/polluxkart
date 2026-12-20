package com.polluxkart;

import com.polluxkart.identity.api.IdentityApi;
import com.polluxkart.identity.api.SessionToken;
import com.polluxkart.identity.api.SignedInUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

/**
 * Finds out who is asking, anew for every request. A controller gets the answer with
 * {@code @AuthenticationPrincipal UserId user}. Spring Security forgets it when the request ends.
 *
 * <p>It refuses nobody. A cookie that is worth nothing makes a stranger of its owner, and the rules in
 * {@link SecurityConfiguration} say what a stranger may do.
 */
class SessionFilter extends OncePerRequestFilter {

  /** The name on log lines. Who it is about, if somebody else, is in the field {@code userId}. */
  private static final String CALLER = "caller";

  /**
   * The role of an admin until they enter the code. Only the addresses for the code name it, so such an
   * admin has no right that nobody thought of.
   */
  static final String NEEDS_CODE = "NEEDS_CODE";

  private final IdentityApi identity;

  SessionFilter(IdentityApi identity) {
    this.identity = identity;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Cookie cookie = WebUtils.getCookie(request, SessionToken.COOKIE);
    SignedInUser user =
        cookie == null || cookie.getValue().isBlank()
            ? null
            : identity.whoIs(new SessionToken(cookie.getValue()));
    if (user == null) {
      chain.doFilter(request, response);
      return;
    }
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                user.id(),
                null,
                AuthorityUtils.createAuthorityList(
                    "ROLE_" + (user.needsCode() ? NEEDS_CODE : user.role()))));
    try (var caller = MDC.putCloseable(CALLER, user.id().value().toString())) {
      chain.doFilter(request, response);
    }
  }
}
