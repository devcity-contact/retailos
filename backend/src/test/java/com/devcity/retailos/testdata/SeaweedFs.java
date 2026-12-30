package com.devcity.retailos.testdata;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;

/**
 * File storage for tests that store files (CATL-07, CATL-08): one SeaweedFS for the whole run, the
 * S3 server of docker compose and staging, with its bucket. A test class registers it with
 * {@code @DynamicPropertySource static void storage(DynamicPropertyRegistry r) {
 * SeaweedFs.register(r); }}, which gives it its own application context.
 */
public final class SeaweedFs {

  public static final String BUCKET = "retailos-test";
  static final String ACCESS_KEY = "retailos-test";
  static final String SECRET_KEY = "retailos-test-secret";

  private static GenericContainer<?> container;

  private SeaweedFs() {}

  /** Starts the storage if it isn't running, makes the bucket, and points the backend at it. */
  public static synchronized void register(DynamicPropertyRegistry registry) {
    if (container == null) {
      container = start();
    }
    String endpoint = "http://" + container.getHost() + ":" + container.getMappedPort(8333);
    registry.add("retailos.storage.bucket", () -> BUCKET);
    registry.add("retailos.storage.endpoint", () -> endpoint);
    registry.add("retailos.storage.access-key", () -> ACCESS_KEY);
    registry.add("retailos.storage.secret-key", () -> SECRET_KEY);
  }

  @SuppressWarnings("resource") // stopped by Testcontainers' reaper when the run ends
  private static GenericContainer<?> start() {
    GenericContainer<?> seaweed =
        new GenericContainer<>("chrislusf/seaweedfs:4.55")
            .withCopyToContainer(
                Transferable.of(
                    ("{\"identities\":[{\"name\":\"test\",\"credentials\":[{\"accessKey\":\"%s\","
                            + "\"secretKey\":\"%s\"}],\"actions\":[\"Admin\",\"Read\",\"Write\","
                            + "\"List\"]}]}")
                        .formatted(ACCESS_KEY, SECRET_KEY)),
                "/etc/seaweedfs/s3.json")
            .withCommand(
                "server",
                "-dir=/data",
                "-ip.bind=0.0.0.0",
                "-s3",
                "-s3.port=8333",
                "-s3.config=/etc/seaweedfs/s3.json")
            .withExposedPorts(8333, 9333)
            .waitingFor(Wait.forHttp("/cluster/status").forPort(9333))
            .withStartupTimeout(Duration.ofMinutes(2));
    seaweed.start();
    URI s3 = URI.create("http://" + seaweed.getHost() + ":" + seaweed.getMappedPort(8333));
    long until = System.nanoTime() + Duration.ofMinutes(1).toNanos();
    while (true) {
      try {
        String buckets =
            seaweed
                .execInContainer(
                    "sh",
                    "-c",
                    "echo 's3.bucket.create -name "
                        + BUCKET
                        + "' | weed shell -master=localhost:9333;"
                        + " echo 's3.bucket.list' | weed shell -master=localhost:9333")
                .getStdout();
        if (buckets.contains(BUCKET) && answers(s3)) {
          return seaweed;
        }
      } catch (Exception e) {
        // Not up yet: try again.
      }
      if (System.nanoTime() > until) {
        throw new IllegalStateException("SeaweedFS didn't make its bucket in a minute");
      }
      try {
        Thread.sleep(500);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
    }
  }

  private static boolean answers(URI s3) {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client
              .send(HttpRequest.newBuilder(s3).build(), HttpResponse.BodyHandlers.discarding())
              .statusCode()
          > 0;
    } catch (Exception e) {
      return false;
    }
  }
}
