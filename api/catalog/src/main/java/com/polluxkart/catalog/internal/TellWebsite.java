package com.polluxkart.catalog.internal;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.web.client.RestClient;

/**
 * Tells the website which of its copies are old, so that nobody sees an old price. When the website does
 * not answer, the news is told again later, like every event.
 */
@Component
class TellWebsite {

  private final RestClient website;

  TellWebsite(WebsiteSettings settings) {
    var connection =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder()
                // Otherwise it asks the website for HTTP/2 first, which Next.js does not answer as we expect.
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2))
                .build());
    connection.setReadTimeout(Duration.ofSeconds(5));
    this.website =
        RestClient.builder()
            .requestFactory(connection)
            .baseUrl(settings.address())
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + settings.secret().reveal())
            .build();
  }

  /** The event has the form that the website expects. */
  @ApplicationModuleListener(
      id = "catalog.tell_website",
      propagation = Propagation.NOT_SUPPORTED)
  void on(WebsiteOutdated event) {
    website.post().uri("/internal/revalidate").body(event).retrieve().toBodilessEntity();
  }
}
