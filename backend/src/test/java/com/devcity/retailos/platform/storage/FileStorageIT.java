package com.devcity.retailos.platform.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.devcity.retailos.platform.web.RequestContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * CATL-07 against SeaweedFS, the S3 server of docker compose and staging: a shop's files are stored
 * under its prefix, read back and removed; a signed link opens one for 5 minutes and nothing else;
 * another shop reaches none of them (INV-01); no work without a shop; readiness goes DOWN with the
 * storage (CORE-14).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FileStorageIT {

  static final String BUCKET = "retailos-test";
  static final String ACCESS_KEY = "retailos-test";
  static final String SECRET_KEY = "retailos-test-secret";

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @Container
  static GenericContainer<?> seaweed =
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

  @DynamicPropertySource
  static void storage(DynamicPropertyRegistry registry) {
    registry.add("retailos.storage.bucket", () -> BUCKET);
    registry.add(
        "retailos.storage.endpoint",
        () -> "http://" + seaweed.getHost() + ":" + seaweed.getMappedPort(8333));
    registry.add("retailos.storage.access-key", () -> ACCESS_KEY);
    registry.add("retailos.storage.secret-key", () -> SECRET_KEY);
  }

  @Autowired FileStorage storage;

  @LocalManagementPort int managementPort;

  static final UUID PHARMACY = UUID.randomUUID();
  static final UUID GROCER = UUID.randomUUID();

  static <T> T as(UUID shop, ScopedValue.CallableOp<T, RuntimeException> work) {
    return RequestContext.forBackgroundWork(shop).call(work);
  }

  /** The bucket, made once the S3 API answers, which comes a little after the cluster. */
  static synchronized void bucket() throws Exception {
    await()
        .atMost(Duration.ofMinutes(1))
        .ignoreExceptions()
        .until(() -> {
          var shell =
              seaweed.execInContainer(
                  "sh",
                  "-c",
                  "echo 's3.bucket.create -name "
                      + BUCKET
                      + "' | weed shell -master=localhost:9333;"
                      + " echo 's3.bucket.list' | weed shell -master=localhost:9333");
          return shell.getStdout().contains(BUCKET)
              && get(URI.create("http://" + seaweed.getHost() + ":" + seaweed.getMappedPort(8333)))
                      .statusCode()
                  > 0;
        });
  }

  static HttpResponse<byte[]> get(URI uri) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofByteArray());
    }
  }

  static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  @Test
  @Order(1)
  void aShopsFileIsStoredReadAndRemoved() throws Exception {
    bucket();

    as(
        PHARMACY,
        () -> {
          storage.put("products/p1/image.jpg", bytes("jpeg bytes"), "image/jpeg");
          return null;
        });
    Optional<byte[]> read = as(PHARMACY, () -> storage.get("products/p1/image.jpg"));
    as(
        PHARMACY,
        () -> {
          storage.delete("products/p1/image.jpg");
          return null;
        });
    Optional<byte[]> gone = as(PHARMACY, () -> storage.get("products/p1/image.jpg"));

    assertThat(read).contains(bytes("jpeg bytes"));
    assertThat(gone).isEmpty();
  }

  @Test
  @Order(2)
  void aSignedLinkOpensTheFileForFiveMinutesAndNothingElse() throws Exception {
    bucket();
    as(
        PHARMACY,
        () -> {
          storage.put("products/p2/image.png", bytes("png bytes"), "image/png");
          return null;
        });

    URI link = as(PHARMACY, () -> storage.link("products/p2/image.png"));
    HttpResponse<byte[]> opened = get(link);
    String path = link.getRawPath();
    HttpResponse<byte[]> elsewhere =
        get(URI.create(link.toString().replace(PHARMACY.toString(), GROCER.toString())));
    HttpResponse<byte[]> unsigned =
        get(URI.create(link.getScheme() + "://" + link.getRawAuthority() + path));

    assertThat(path).isEqualTo("/" + BUCKET + "/tenants/" + PHARMACY + "/products/p2/image.png");
    assertThat(link.getRawQuery()).contains("X-Amz-Expires=300");
    assertThat(opened.statusCode()).isEqualTo(200);
    assertThat(opened.body()).isEqualTo(bytes("png bytes"));
    assertThat(opened.headers().firstValue("content-type")).contains("image/png");
    assertThat(elsewhere.statusCode()).isEqualTo(403);
    assertThat(unsigned.statusCode()).isEqualTo(403);
  }

  @Test
  @Order(3)
  void anotherShopReachesNoneOfItsFiles() throws Exception {
    bucket();
    as(
        PHARMACY,
        () -> {
          storage.put("shared-name.txt", bytes("pharmacy"), "text/plain");
          return null;
        });

    Optional<byte[]> seen = as(GROCER, () -> storage.get("shared-name.txt"));
    as(
        GROCER,
        () -> {
          storage.put("shared-name.txt", bytes("grocer"), "text/plain");
          storage.delete("shared-name.txt");
          return null;
        });

    assertThat(seen).isEmpty();
    assertThat(as(PHARMACY, () -> storage.get("shared-name.txt"))).contains(bytes("pharmacy"));
  }

  @Test
  @Order(4)
  void withoutAShopNothingIsStored() {
    assertThatThrownBy(() -> storage.put("x.txt", bytes("x"), "text/plain"))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> storage.link("x.txt")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  @Order(5)
  void readinessGoesDownWithTheStorage() throws Exception {
    bucket();
    URI readiness = URI.create("http://localhost:" + managementPort + "/actuator/health/readiness");
    assertThat(get(readiness).statusCode()).isEqualTo(200);

    seaweed.stop();

    await().atMost(Duration.ofSeconds(30)).until(() -> get(readiness).statusCode() == 503);
    assertThat(new String(get(readiness).body(), StandardCharsets.UTF_8))
        .isEqualTo("{\"status\":\"DOWN\"}");
  }
}
