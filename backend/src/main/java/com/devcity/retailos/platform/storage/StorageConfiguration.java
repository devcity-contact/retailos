package com.devcity.retailos.platform.storage;

import java.net.URI;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * The {@link FileStorage} for this environment (CATL-07): S3 when {@code retailos.storage.bucket}
 * is set, otherwise one that refuses. Our own settings, as for mail, so an empty bucket means
 * "none" in tests while staging and production require one. Also the {@code storage} health check,
 * which readiness includes (CORE-14).
 */
@Configuration(proxyBeanMethods = false)
class StorageConfiguration {

  private static final Logger log = LoggerFactory.getLogger(StorageConfiguration.class);

  @Bean
  FileStorage fileStorage(
      @Value("${retailos.storage.bucket:}") String bucket,
      @Value("${retailos.storage.endpoint:}") String endpoint,
      @Value("${retailos.storage.public-endpoint:}") String publicEndpoint,
      @Value("${retailos.storage.region:us-east-1}") String region,
      @Value("${retailos.storage.access-key:}") String accessKey,
      @Value("${retailos.storage.secret-key:}") String secretKey,
      @Value("${retailos.storage.path-style:true}") boolean pathStyle) {
    if (bucket.isBlank()) {
      log.warn("No file storage set (S3_BUCKET): storing and reading files is refused.");
      return new UnconfiguredFileStorage();
    }
    StaticCredentialsProvider credentials =
        StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
    S3Configuration s3Settings =
        S3Configuration.builder().pathStyleAccessEnabled(pathStyle).build();
    var client =
        S3Client.builder()
            .region(Region.of(region))
            .credentialsProvider(credentials)
            .serviceConfiguration(s3Settings)
            // The SDK's own HTTP client (Apache HttpClient 5): 2 s to connect, 30 s per read;
            // a whole call, retries included, at most 60 s.
            .overrideConfiguration(o -> o.apiCallTimeout(Duration.ofSeconds(60)));
    var presigner =
        S3Presigner.builder()
            .region(Region.of(region))
            .credentialsProvider(credentials)
            .serviceConfiguration(s3Settings);
    if (!endpoint.isBlank()) {
      client.endpointOverride(URI.create(endpoint));
    }
    String linkEndpoint = publicEndpoint.isBlank() ? endpoint : publicEndpoint;
    if (!linkEndpoint.isBlank()) {
      presigner.endpointOverride(URI.create(linkEndpoint));
    }
    return new S3FileStorage(client.build(), presigner.build(), bucket);
  }

  /** {@code storage}: UP while the bucket answers; UP too when there is no storage to ask. */
  @Bean
  HealthIndicator storageHealthIndicator(FileStorage fileStorage) {
    return () -> {
      if (!(fileStorage instanceof S3FileStorage s3)) {
        return Health.up().withDetail("configured", false).build();
      }
      return s3.reachable() ? Health.up().build() : Health.down().build();
    };
  }
}
