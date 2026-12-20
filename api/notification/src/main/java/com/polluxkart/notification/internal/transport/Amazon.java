package com.polluxkart.notification.internal.transport;

import java.net.URI;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.InstanceProfileCredentialsProvider;
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder;
import software.amazon.awssdk.awscore.client.builder.AwsSyncClientBuilder;
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;

/**
 * How we reach one of Amazon's services.
 *
 * @param rights who we are there
 * @param address null for Amazon's own. Tests have a stand-in at another one
 */
record Amazon(
    String region, AwsCredentialsProvider rights, @Nullable URI address, Duration longestWait) {

  /** With the rights of the server that we run on, and nothing else. So no key exists to be stolen. */
  static Amazon in(String region) {
    return new Amazon(
        region, InstanceProfileCredentialsProvider.create(), null, Duration.ofSeconds(5));
  }

  /** One try only. Both the emails and the reports have a job that tries again by itself. */
  <B extends AwsClientBuilder<B, C> & AwsSyncClientBuilder<B, C>, C> C reach(B service) {
    return service
        .region(Region.of(region))
        .credentialsProvider(rights)
        .endpointOverride(address)
        .httpClientBuilder(
            UrlConnectionHttpClient.builder()
                .connectionTimeout(longestWait)
                .socketTimeout(longestWait))
        .overrideConfiguration(
            settings ->
                settings
                    .apiCallTimeout(longestWait)
                    .retryStrategy(AwsRetryStrategy.doNotRetry()))
        .build();
  }
}
