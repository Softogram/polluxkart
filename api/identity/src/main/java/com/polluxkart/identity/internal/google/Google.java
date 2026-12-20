package com.polluxkart.identity.internal.google;

import com.polluxkart.identity.internal.IdentityErrorCode;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.ServiceException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.oidc.authentication.OidcAuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

/**
 * Asks Google who somebody is. Their browser goes to Google and comes back with a code, and we exchange the
 * code there for an answer that Google has signed. Spring Security makes the secrets and checks the answer.
 */
@Component
public class Google {

  /** Where the browser comes back to. Google sends it only to addresses that the shop has registered. */
  public static final String CALLBACK = "/api/v1/auth/google/callback";

  static final Duration CONNECT_WITHIN = Duration.ofSeconds(2);
  static final Duration ANSWER_WITHIN = Duration.ofSeconds(5);

  /**
   * Three secrets that the browser keeps while it is at Google.
   *
   * @param state shows that the browser that comes back is the one that left
   * @param nonce shows that Google's answer was made for this sign-in and not for an earlier one
   * @param verifier shows Google that whoever brings the code is the one who asked for it
   */
  public record Question(String state, String nonce, String verifier) {

    /** Spring Security skips the check of a nonce that is not there, so an empty one is refused here. */
    public Question {
      if (state.isBlank() || nonce.isBlank() || verifier.isBlank()) {
        throw new IllegalArgumentException("one of the three is missing");
      }
    }

    @Override
    public String toString() {
      return "Question";
    }
  }

  public record Departure(URI page, Question question) {}

  private final ClientRegistration shop;
  private final DefaultOAuth2AuthorizationRequestResolver departures;
  private final OidcAuthorizationCodeAuthenticationProvider answers;

  Google(GoogleSettings settings) {
    this.shop =
        ClientRegistration.withRegistrationId("google")
            .clientId(settings.clientId())
            .clientSecret(settings.clientSecret().reveal())
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("{baseUrl}" + CALLBACK)
            // We ask for the address and nothing else, not even for the name.
            .scope(OidcScopes.OPENID, OidcScopes.EMAIL)
            .authorizationUri(settings.signInPage())
            .tokenUri(settings.tokenAddress())
            .jwkSetUri(settings.keyAddress())
            .issuerUri(settings.issuer())
            .build();
    this.departures =
        new DefaultOAuth2AuthorizationRequestResolver(new InMemoryClientRegistrationRepository(shop));
    // Otherwise whoever signs out on a shared computer is signed in again with one click.
    this.departures.setAuthorizationRequestCustomizer(
        request -> request.additionalParameters(more -> more.put("prompt", "select_account")));

    var requests =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(CONNECT_WITHIN).build());
    requests.setReadTimeout(ANSWER_WITHIN);
    var exchange = new RestClientAuthorizationCodeTokenResponseClient();
    exchange.setRestClient(
        RestClient.builder()
            .requestFactory(requests)
            .configureMessageConverters(
                converters -> {
                  converters.addCustomConverter(new FormHttpMessageConverter());
                  converters.addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter());
                })
            .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
            .build());
    this.answers =
        new OidcAuthorizationCodeAuthenticationProvider(
            exchange, request -> new DefaultOidcUser(List.of(), request.getIdToken()));
    // One for all, because it remembers Google's keys for a while.
    JwtDecoder reader = reader(new RestTemplate(requests));
    this.answers.setJwtDecoderFactory(registration -> reader);
  }

  private JwtDecoder reader(RestTemplate requests) {
    var reader =
        NimbusJwtDecoder.withJwkSetUri(shop.getProviderDetails().getJwkSetUri())
            .restOperations(requests)
            .build();
    reader.setJwtValidator(
        JwtValidators.createDefaultWithValidators(List.of(new OidcIdTokenValidator(shop))));
    reader.setClaimSetConverter(OidcIdTokenDecoderFactory.createDefaultClaimTypeConverter());
    return reader;
  }

  public Departure departure(HttpServletRequest request) {
    OAuth2AuthorizationRequest departure =
        departures.resolve(request, shop.getRegistrationId());
    return new Departure(
        URI.create(departure.getAuthorizationRequestUri()),
        new Question(
            departure.getState(),
            departure.getAttribute(OidcParameterNames.NONCE),
            departure.getAttribute(PkceParameterNames.CODE_VERIFIER)));
  }

  /**
   * @param cameBackTo the address that the browser came back to, without what follows the question mark
   */
  public GoogleProfile profile(Question question, String cameBackTo, String state, String code) {
    var asked =
        OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri(shop.getProviderDetails().getAuthorizationUri())
            .clientId(shop.getClientId())
            .redirectUri(cameBackTo)
            .scopes(shop.getScopes())
            .state(question.state())
            .attributes(
                kept -> {
                  kept.put(OidcParameterNames.NONCE, question.nonce());
                  kept.put(PkceParameterNames.CODE_VERIFIER, question.verifier());
                })
            .build();
    var brought =
        OAuth2AuthorizationResponse.success(code).redirectUri(cameBackTo).state(state).build();
    OidcUser user;
    try {
      user =
          (OidcUser)
              answers
                  .authenticate(
                      new OAuth2LoginAuthenticationToken(
                          shop, new OAuth2AuthorizationExchange(asked, brought)))
                  .getPrincipal();
    } catch (OAuth2AuthenticationException e) {
      // Only the kind of mistake, because the rest can repeat what Google says about somebody.
      throw new ServiceException(
          IdentityErrorCode.GOOGLE_FAILED, "Google sign-in: " + e.getError().getErrorCode());
    }
    if (!Boolean.TRUE.equals(user.getEmailVerified()) || !EmailAddress.isValid(user.getEmail())) {
      throw new ServiceException(
          IdentityErrorCode.GOOGLE_EMAIL_UNCONFIRMED, "Google has not confirmed the address");
    }
    return new GoogleProfile(
        user.getSubject(), new EmailAddress(user.getEmail()), runsTheAddress(user));
  }

  /** Google's own rule: an address at gmail.com, or one of an organisation whose emails Google handles. */
  private static boolean runsTheAddress(OidcUser user) {
    return user.getEmail().toLowerCase(Locale.ROOT).endsWith("@gmail.com")
        || user.hasClaim("hd");
  }
}
