package com.polluxkart.invoice.internal.store;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.InstanceProfileCredentialsProvider;
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/** A private bucket of Amazon's storage. It writes and reads files, and never deletes one or gives one an address. */
final class S3InvoiceStore implements InvoiceStore {

  private final S3Client s3;
  private final String bucket;

  /** @param address null for Amazon's own. Tests have a stand-in at another one */
  S3InvoiceStore(
      String region,
      String bucket,
      AwsCredentialsProvider rights,
      @Nullable URI address,
      Duration longestWait) {
    this.bucket = bucket;
    this.s3 =
        S3Client.builder()
            .region(Region.of(region))
            .credentialsProvider(rights)
            .endpointOverride(address)
            // Amazon puts the name of the bucket in front of its own address. A stand-in has only one.
            .forcePathStyle(address != null)
            .httpClientBuilder(
                UrlConnectionHttpClient.builder()
                    .connectionTimeout(longestWait)
                    .socketTimeout(longestWait))
            // Whoever waits for a file can ask again, and an invoice without its file is tried again by itself.
            .overrideConfiguration(
                settings ->
                    settings
                        .apiCallTimeout(longestWait)
                        .retryStrategy(AwsRetryStrategy.doNotRetry()))
            .build();
  }

  /** With the rights of the server that we run on, and nothing else. So no key exists to be stolen. */
  static S3InvoiceStore in(String region, String bucket) {
    return new S3InvoiceStore(
        region, bucket, InstanceProfileCredentialsProvider.create(), null, Duration.ofSeconds(10));
  }

  @Override
  public void put(String name, byte[] pdf) throws IOException {
    try {
      s3.putObject(
          file -> file.bucket(bucket).key(name).contentType("application/pdf"), RequestBody.fromBytes(pdf));
    } catch (SdkException e) {
      throw new IOException("Amazon did not store " + name, e);
    }
  }

  @Override
  public byte[] get(String name) throws IOException {
    try {
      return s3.getObjectAsBytes(file -> file.bucket(bucket).key(name)).asByteArray();
    } catch (SdkException e) {
      throw new IOException("Amazon did not give " + name, e);
    }
  }
}
