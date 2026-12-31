package com.polluxkart;

import com.polluxkart.identity.api.IdentityApi;
import com.polluxkart.shared.ErrorCode;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.security.web.header.writers.CacheControlHeadersWriter;
import org.springframework.security.web.header.writers.ContentSecurityPolicyHeaderWriter;
import org.springframework.security.web.header.writers.HstsHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.XContentTypeOptionsHeaderWriter;

/** Who may call what. An address that is not named here is closed to strangers. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication
class SecurityConfiguration {

  @Bean
  SecurityFilterChain shop(HttpSecurity http, ProblemResponses problems, IdentityApi identity)
      throws Exception {
    return http.authorizeHttpRequests(
            requests ->
                requests
                    // The error page of a request that was already judged.
                    .dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers("/api/v1/admin/**")
                    .hasRole("ADMIN")
                    // How an admin who has only entered the password goes on.
                    .requestMatchers("/api/v1/me/authenticator", "/api/v1/auth/code")
                    .hasAnyRole(SessionFilter.NEEDS_CODE, "ADMIN")
                    // Shoppers write reviews. A review by somebody who works for the shop is not independent (#160).
                    // Reading one's own answers an admin too, that they write none, so a product's page that an
                    // admin opens asks nothing that is refused.
                    .requestMatchers(HttpMethod.GET, "/api/v1/reviews/mine/**")
                    .hasAnyRole("CUSTOMER", "ADMIN")
                    .requestMatchers("/api/v1/reviews/mine/**")
                    .hasRole("CUSTOMER")
                    .requestMatchers(
                        HttpMethod.GET,
                        "/api/v1/health",
                        "/api/v1/csrf",
                        "/api/v1/categories",
                        "/api/v1/categories/{slug}/products",
                        "/api/v1/brands",
                        "/api/v1/brands/{slug}",
                        "/api/v1/brands/{slug}/products",
                        "/api/v1/products",
                        "/api/v1/products/{slug}",
                        "/api/v1/compare",
                        "/api/v1/product-addresses",
                        "/api/v1/search",
                        "/api/v1/availability",
                        "/api/v1/delivery-estimate",
                        // Only published reviews, the same for everybody (#160).
                        "/api/v1/reviews",
                        "/api/v1/reviews/summaries",
                        // Who sells, which every page shows by law (#171).
                        "/api/v1/seller",
                        // The sentence above the header of every page (#438).
                        "/api/v1/news-bar",
                        "/api/v1/auth/session",
                        "/api/v1/auth/google/start",
                        "/api/v1/auth/google/callback")
                    .permitAll()
                    // The cart of the browser that asks, which the cart finds by its own cookie.
                    .requestMatchers(
                        "/api/v1/cart",
                        "/api/v1/cart/items",
                        "/api/v1/cart/items/{sku}",
                        "/api/v1/cart/items/{sku}/price-seen")
                    .permitAll()
                    .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/auth/register",
                        "/api/v1/auth/verify-email",
                        "/api/v1/auth/password-reset/request",
                        "/api/v1/auth/password-reset/confirm",
                        "/api/v1/auth/login",
                        "/api/v1/auth/logout")
                    .permitAll()
                    // A page can break for a stranger too.
                    .requestMatchers(HttpMethod.POST, "/api/v1/error-reports")
                    .permitAll()
                    // Their signature proves who sent them.
                    .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/**")
                    .permitAll()
                    // Only on the internal port, which no stranger can reach.
                    .requestMatchers(HttpMethod.GET, "/actuator/health/**")
                    .permitAll()
                    .anyRequest()
                    .hasAnyRole("CUSTOMER", "ADMIN"))
        // First of all, so that every refusal below has its caller in the log.
        .addFilterBefore(new SessionFilter(identity), CsrfFilter.class)
        .csrf(
            csrf ->
                csrf.csrfTokenRepository(tokenCookie())
                    // Not the ready-made csrf.spa(), which sends the cookie with every answer. An
                    // answer that is kept for others must not carry one visitor's token.
                    .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                    // Spring Security would take each request with a session for a new sign-in, and
                    // delete this cookie with every answer.
                    .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                    // A report of an error changes nothing for the visitor, and a page that broke may have no
                    // token. Another website cannot send one: it is JSON, and a browser asks us first.
                    .ignoringRequestMatchers("/api/v1/webhooks/**", "/api/v1/error-reports"))
        .exceptionHandling(
            refusals ->
                refusals
                    .authenticationEntryPoint(
                        (request, response, e) ->
                            problems.write(request, response, CommonErrorCode.UNAUTHENTICATED, e))
                    .accessDeniedHandler(
                        (request, response, e) ->
                            problems.write(request, response, reasonFor(e, request), e)))
        // Our sessions are our own, so the server never starts one of its own kind.
        .sessionManagement(
            sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .logout(AbstractHttpConfigurer::disable)
        // Sent by the filter below, which also covers what is refused before this point.
        .headers(AbstractHttpConfigurer::disable)
        .build();
  }

  private static ErrorCode reasonFor(AccessDeniedException refusal, HttpServletRequest request) {
    if (refusal instanceof CsrfException) {
      return CommonErrorCode.CSRF_INVALID;
    }
    return request.isUserInRole(SessionFilter.NEEDS_CODE)
        ? CommonErrorCode.TOTP_REQUIRED
        : CommonErrorCode.FORBIDDEN;
  }

  /**
   * Our pages read this cookie and repeat it in a header, which another website cannot do. The browser
   * accepts a name that starts with {@code __Host-} only from this exact host, so a page on a subdomain
   * cannot plant a value of its own.
   */
  private static CookieCsrfTokenRepository tokenCookie() {
    var tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
    tokens.setCookieName("__Host-XSRF-TOKEN");
    tokens.setCookieCustomizer(cookie -> cookie.secure(true).sameSite("Lax").path("/"));
    return tokens;
  }

  /** In front of everything that can refuse a request, so that every answer has these. */
  @Bean
  FilterRegistrationBean<HeaderWriterFilter> securityHeaders() {
    var https = new HstsHeaderWriter(Duration.ofDays(30).toSeconds(), false);
    var filter =
        new FilterRegistrationBean<>(
            new HeaderWriterFilter(
                List.of(
                    new XContentTypeOptionsHeaderWriter(),
                    new ReferrerPolicyHeaderWriter(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN),
                    // An answer of the API is data. Opened as a page, it may load and do nothing.
                    new ContentSecurityPolicyHeaderWriter(
                        "default-src 'none'; frame-ancestors 'none'"),
                    // Unless the endpoint itself says how long its answer may be kept.
                    new CacheControlHeadersWriter(),
                    https)));
    filter.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
    return filter;
  }
}
