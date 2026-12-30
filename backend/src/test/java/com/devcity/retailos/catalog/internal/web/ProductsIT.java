package com.devcity.retailos.catalog.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * CATL-03 over HTTP: products made with their first SKU, found by name, SKU code or barcode,
 * changed from the version read, archived and restored, every change audited, and only for
 * catalog.edit.
 */
class ProductsIT extends CatalogWebTest {

  UUID medicine;
  UUID painRelief;
  UUID vat;
  UUID strip;

  @BeforeEach
  void setUp() {
    aShop();
    medicine = shop.category();
    painRelief =
        WebIntegrationTest.owner
            .sql(
                "insert into category (tenant_id, parent_id, name) values (:t, :p, 'Pain relief')"
                    + " returning id")
            .param("t", shop.tenant())
            .param("p", medicine)
            .query(UUID.class)
            .single();
    vat = shop.taxRate();
    strip = shop.unit();
  }

  String body(String name, UUID category, String sku) {
    return ("{\"name\":\"%s\",\"nameSi\":\"පැනඩෝල්\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\","
            + "\"batchTracked\":true,\"sku\":{\"skuCode\":\"%s\",\"variantLabel\":\"500 mg\","
            + "\"baseUnitId\":\"%s\"}}")
        .formatted(name, category, vat, sku, strip);
  }

  JsonNode create(String name, UUID category, String sku) throws Exception {
    return json(send("POST", "/api/v1/products", manager, body(name, category, sku), null), 201);
  }

  @Test
  void aManagerMakesAProductWithItsFirstSku() throws Exception {
    HttpResponse<String> made =
        send(
            "POST",
            "/api/v1/products",
            manager,
            body(" Panadol 500mg ", painRelief, "PAN-500"),
            null);

    JsonNode product = json(made, 201);
    assertThat(product.get("name").asString()).isEqualTo("Panadol 500mg");
    assertThat(product.get("nameSi").asString()).isEqualTo("පැනඩෝල්");
    assertThat(product.get("batchTracked").asBoolean()).isTrue();
    assertThat(product.get("skus")).hasSize(1);
    assertThat(product.get("skus").get(0).get("skuCode").asString()).isEqualTo("PAN-500");
    assertThat(product.get("skus").get(0).get("baseUnitId").asString()).isEqualTo(strip.toString());
    assertThat(made.headers().firstValue("ETag")).hasValue("\"0\"");
    JsonNode read =
        json(
            send("GET", "/api/v1/products/" + product.get("id").asString(), pricer, null, null),
            200);
    assertThat(read.get("skus").get(0).get("variantLabel").asString()).isEqualTo("500 mg");
    assertThat(audit("product")).containsExactly("product.created Panadol 500mg");
  }

  @Test
  void itsCategoryBrandTaxRateAndUnitMustBeTheShopsAndItsSkuCodeFree() throws Exception {
    create("Panadol", medicine, "PAN-500");
    String archived =
        WebIntegrationTest.owner
            .sql(
                "insert into brand (tenant_id, name, archived_at) values (:t, 'Gone', now())"
                    + " returning id")
            .param("t", shop.tenant())
            .query(UUID.class)
            .single()
            .toString();

    JsonNode refused =
        json(
            send(
                "POST",
                "/api/v1/products",
                manager,
                ("{\"name\":\"X\",\"categoryId\":\"%s\",\"brandId\":\"%s\",\"taxRateId\":\"%s\","
                     + "\"batchTracked\":false,\"sku\":{\"skuCode\":\"pan-500\",\"baseUnitId\":\"%s\"}}")
                    .formatted(UUID.randomUUID(), archived, UUID.randomUUID(), UUID.randomUUID()),
                null),
            400);

    assertThat(refused.get("errors").toString())
        .contains(
            "\"categoryId\"",
            "\"brandId\"",
            "\"taxRateId\"",
            "\"sku.baseUnitId\"",
            "\"sku.skuCode\"",
            "CODE_TAKEN");
  }

  @Test
  void productsAreFoundByNameSkuCodeOrBarcodeAndByCategory() throws Exception {
    JsonNode panadol = create("Panadol 500mg", painRelief, "PAN-500");
    create("Samaposha", medicine, "SAM-1");
    create("Anchor milk powder", medicine, "ANC-400");
    WebIntegrationTest.owner
        .sql(
            "insert into barcode (tenant_id, sku_id, code, type) values (:t, :s, '4792024011234',"
                + " 'EAN13')")
        .param("t", shop.tenant())
        .param("s", UUID.fromString(panadol.get("skus").get(0).get("id").asString()))
        .update();

    assertThat(names(items("")))
        .containsExactly("Anchor milk powder", "Panadol 500mg", "Samaposha");
    assertThat(names(items("q=pana"))).containsExactly("Panadol 500mg");
    assertThat(names(items("q=anc-4"))).containsExactly("Anchor milk powder");
    assertThat(names(items("q=4792024011234"))).containsExactly("Panadol 500mg");
    assertThat(names(items("q=479202"))).isEmpty();
    assertThat(names(items("q=%E0%B6%B4%E0%B7%90%E0%B6%B1"))).hasSize(3);
    assertThat(names(items("categoryId=" + medicine))).hasSize(3);
    assertThat(names(items("categoryId=" + painRelief))).containsExactly("Panadol 500mg");

    JsonNode first = json(send("GET", "/api/v1/products?limit=2", manager, null, null), 200);
    assertThat(names(first.get("items"))).containsExactly("Anchor milk powder", "Panadol 500mg");
    JsonNode second =
        json(
            send(
                "GET",
                "/api/v1/products?limit=2&cursor=" + first.get("nextCursor").asString(),
                manager,
                null,
                null),
            200);
    assertThat(names(second.get("items"))).containsExactly("Samaposha");
  }

  JsonNode items(String query) throws Exception {
    return json(send("GET", "/api/v1/products?" + query, manager, null, null), 200).get("items");
  }

  @Test
  void aChangeNeedsTheVersionReadAndArchivingHidesItFromTheList() throws Exception {
    String id = create("Panadol", medicine, "PAN-500").get("id").asString();
    String change =
        ("{\"name\":\"Panadol"
                + " Extra\",\"nameTa\":\"பனடோல்\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\","
                + "\"batchTracked\":false}")
            .formatted(painRelief, vat);

    HttpResponse<String> changed = send("PUT", "/api/v1/products/" + id, manager, change, "\"0\"");

    JsonNode product = json(changed, 200);
    assertThat(product.get("name").asString()).isEqualTo("Panadol Extra");
    assertThat(product.get("nameSi").isNull()).isTrue();
    assertThat(product.get("categoryId").asString()).isEqualTo(painRelief.toString());
    assertThat(changed.headers().firstValue("ETag")).hasValue("\"1\"");
    assertThat(send("PUT", "/api/v1/products/" + id, manager, change, "\"0\"").statusCode())
        .isEqualTo(412);

    JsonNode archived =
        json(send("POST", "/api/v1/products/" + id + "/archive", manager, null, null), 200);
    assertThat(archived.get("archived").asBoolean()).isTrue();
    assertThat(items("")).isEmpty();
    assertThat(names(items("status=ARCHIVED"))).containsExactly("Panadol Extra");
    json(send("POST", "/api/v1/products/" + id + "/restore", manager, null, null), 200);
    assertThat(names(items(""))).containsExactly("Panadol Extra");
    assertThat(audit("product"))
        .containsExactly(
            "product.created Panadol",
            "product.changed Panadol Extra",
            "product.archived Panadol Extra",
            "product.restored Panadol Extra");
  }

  @Test
  void aCategoryArchivedSinceMayStayButNotBeChosen() throws Exception {
    String id = create("Panadol", painRelief, "PAN-500").get("id").asString();
    WebIntegrationTest.owner
        .sql("update category set archived_at = now() where id = :id")
        .param("id", painRelief)
        .update();
    String keep =
        ("{\"name\":\"Panadol"
                + " 2\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":true}")
            .formatted(painRelief, vat);

    json(send("PUT", "/api/v1/products/" + id, manager, keep, "\"0\""), 200);
    assertThat(
            fieldCode(
                json(
                    send(
                        "POST",
                        "/api/v1/products",
                        manager,
                        body("Other", painRelief, "OTH-1"),
                        null),
                    400)))
        .isEqualTo("categoryId INVALID");
  }

  @Test
  void onlyCatalogEditorsChangeThemAndCashiersCantReadThem() throws Exception {
    String id = create("Panadol", medicine, "PAN-500").get("id").asString();
    String receiver = tokenFor(person(shop.branch(), "stock.receive"));

    assertThat(send("GET", "/api/v1/products", receiver, null, null).statusCode()).isEqualTo(200);
    assertThat(send("GET", "/api/v1/products", cashier, null, null).statusCode()).isEqualTo(403);
    assertThat(send("GET", "/api/v1/products/" + id, cashier, null, null).statusCode())
        .isEqualTo(403);
    for (String token : new String[] {cashier, pricer, receiver}) {
      assertThat(
              send("POST", "/api/v1/products", token, body("X", medicine, "X-1"), null)
                  .statusCode())
          .isEqualTo(403);
      assertThat(
              send(
                      "PUT",
                      "/api/v1/products/" + id,
                      token,
                      "{\"name\":\"X\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":false}"
                          .formatted(medicine, vat),
                      "\"0\"")
                  .statusCode())
          .isEqualTo(403);
      assertThat(
              send("POST", "/api/v1/products/" + id + "/archive", token, null, null).statusCode())
          .isEqualTo(403);
      assertThat(
              send("POST", "/api/v1/products/" + id + "/restore", token, null, null).statusCode())
          .isEqualTo(403);
    }
  }
}
