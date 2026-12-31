package com.devcity.retailos.catalog.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.devcity.retailos.catalog.events.BarcodeChanged;
import com.devcity.retailos.catalog.events.ProductChanged;
import com.devcity.retailos.catalog.events.SkuChanged;
import com.devcity.retailos.platform.event.DomainEvent;
import com.devcity.retailos.testdata.SeaweedFs;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * CATL-09 over HTTP: every catalog change publishes its event through the outbox, after the commit,
 * as the shop it happened in, with the new version; a refused change publishes nothing.
 */
@Import(CatalogEventsIT.Heard.class)
class CatalogEventsIT extends CatalogWebTest {

  @DynamicPropertySource
  static void storage(DynamicPropertyRegistry registry) {
    SeaweedFs.register(registry);
  }

  /** Stands in for the sync change log and reporting: keeps every catalog event it gets. */
  @TestConfiguration(proxyBeanMethods = false)
  static class Heard {

    static final List<DomainEvent> events = new CopyOnWriteArrayList<>();

    @ApplicationModuleListener(id = "test.catalog-products")
    void on(ProductChanged event) {
      events.add(event);
    }

    @ApplicationModuleListener(id = "test.catalog-skus")
    void on(SkuChanged event) {
      events.add(event);
    }

    @ApplicationModuleListener(id = "test.catalog-barcodes")
    void on(BarcodeChanged event) {
      events.add(event);
    }
  }

  UUID product;
  UUID sku;

  @BeforeEach
  void setUp() throws Exception {
    aShop();
    Heard.events.clear();
    JsonNode made =
        json(
            send(
                "POST",
                "/api/v1/products",
                manager,
                ("{\"name\":\"Panadol\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":false,"
                     + "\"sku\":{\"skuCode\":\"PAN-500\",\"baseUnitId\":\"%s\","
                     + "\"barcode\":{\"code\":\"4791234567891\",\"type\":\"EAN13\"}}}")
                    .formatted(shop.category(), shop.taxRate(), shop.unit()),
                null),
            201);
    product = UUID.fromString(made.get("id").asString());
    sku = UUID.fromString(made.get("skus").get(0).get("id").asString());
  }

  /** The shop's events once {@code count} of them have arrived, in no particular order. */
  List<DomainEvent> heard(int count) {
    await().until(() -> mine().size() >= count);
    return mine();
  }

  List<DomainEvent> mine() {
    return Heard.events.stream().filter(e -> shop.tenant().equals(e.tenantId())).toList();
  }

  HttpResponse<String> upload(byte[] content) throws Exception {
    String boundary = "----retailos" + UUID.randomUUID();
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"photo\""
                + "\r\nContent-Type: application/octet-stream\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    body.write(content);
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    HttpRequest request =
        HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/v1/products/" + product + "/image"))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + manager)
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  <T extends DomainEvent> List<T> of(Class<T> type, List<DomainEvent> events) {
    return events.stream().filter(type::isInstance).map(type::cast).toList();
  }

  @Test
  void aNewProductPublishesItsProductSkuAndBarcode() {
    List<DomainEvent> events = heard(3);

    assertThat(of(ProductChanged.class, events))
        .singleElement()
        .satisfies(e -> {
          assertThat(e.productId()).isEqualTo(product);
          assertThat(e.version()).isZero();
          assertThat(e.eventId()).isNotNull();
          assertThat(e.occurredAt()).isNotNull();
        });
    assertThat(of(SkuChanged.class, events))
        .singleElement()
        .satisfies(e -> {
          assertThat(e.skuId()).isEqualTo(sku);
          assertThat(e.productId()).isEqualTo(product);
        });
    assertThat(of(BarcodeChanged.class, events))
        .singleElement()
        .satisfies(e -> {
          assertThat(e.code()).isEqualTo("4791234567891");
          assertThat(e.skuId()).isEqualTo(sku);
          assertThat(e.productId()).isEqualTo(product);
          assertThat(e.removed()).isFalse();
        });
    assertThat(events).extracting(DomainEvent::eventId).doesNotHaveDuplicates();
  }

  @Test
  void aChangeAnArchiveAndAPhotoEachPublishTheNewVersion() throws Exception {
    heard(3);
    Heard.events.clear();
    String change =
        "{\"name\":\"Panadol Extra\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":false}"
            .formatted(shop.category(), shop.taxRate());

    json(send("PUT", "/api/v1/products/" + product, manager, change, "\"0\""), 200);
    json(send("POST", "/api/v1/products/" + product + "/archive", manager, null, null), 200);
    json(send("POST", "/api/v1/products/" + product + "/restore", manager, null, null), 200);
    assertThat(upload(ProductImagesIT.image("png", 20, 20, Color.RED)).statusCode()).isEqualTo(200);

    assertThat(of(ProductChanged.class, heard(4)))
        .extracting(ProductChanged::version)
        .containsExactlyInAnyOrder(1L, 2L, 3L, 4L);
  }

  @Test
  void anSkuChangeAndABarcodeRemovalArePublished() throws Exception {
    heard(3);
    Heard.events.clear();

    json(
        send(
            "PUT",
            "/api/v1/skus/" + sku,
            manager,
            "{\"skuCode\":\"PAN-500-S\",\"soldByWeight\":false,\"archived\":false}",
            "\"0\""),
        200);
    assertThat(
            send("DELETE", "/api/v1/skus/" + sku + "/barcodes/4791234567891", manager, null, null)
                .statusCode())
        .isEqualTo(204);

    List<DomainEvent> events = heard(2);
    assertThat(of(SkuChanged.class, events))
        .singleElement()
        .satisfies(e -> assertThat(e.version()).isEqualTo(1L));
    assertThat(of(BarcodeChanged.class, events))
        .singleElement()
        .satisfies(e -> {
          assertThat(e.code()).isEqualTo("4791234567891");
          assertThat(e.removed()).isTrue();
        });
  }

  @Test
  void aRefusedChangePublishesNothing() throws Exception {
    heard(3);
    Heard.events.clear();

    send(
        "PUT",
        "/api/v1/products/" + product,
        manager,
        "{\"name\":\"\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":false}"
            .formatted(shop.category(), shop.taxRate()),
        "\"0\"");
    send(
        "POST",
        "/api/v1/skus/" + sku + "/barcodes",
        manager,
        "{\"code\":\"123\",\"type\":\"EAN13\"}",
        null);
    // A later change is heard, so the refused ones had their chance to arrive.
    json(send("POST", "/api/v1/products/" + product + "/archive", manager, null, null), 200);

    assertThat(heard(1)).singleElement().isInstanceOf(ProductChanged.class);
  }
}
