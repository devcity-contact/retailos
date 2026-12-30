package com.devcity.retailos.catalog.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * CATL-04 over HTTP: a product's variants, with codes unique in the shop, a base unit that never
 * changes, weighing only in a decimal unit, a reorder level no finer than the unit, and at least
 * one active SKU; audited, and only for catalog.edit.
 */
class SkusIT extends CatalogWebTest {

  String product;
  String firstSku;
  UUID strip;
  UUID kg;

  @BeforeEach
  void setUp() throws Exception {
    aShop();
    strip = shop.unit();
    kg =
        WebIntegrationTest.owner
            .sql(
                "insert into unit (tenant_id, name, symbol, decimals) values (:t, 'Kilogram', 'kg',"
                    + " 3) returning id")
            .param("t", shop.tenant())
            .query(UUID.class)
            .single();
    JsonNode made =
        json(
            send(
                "POST",
                "/api/v1/products",
                manager,
                ("{\"name\":\"Dhal\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":false,\"sku\":{\"skuCode\":\"DHAL-1KG\",\"variantLabel\":\"1"
                     + " kg pack\",\"baseUnitId\":\"%s\",\"reorderLevel\":\"20\"}}")
                    .formatted(shop.category(), shop.taxRate(), strip),
                null),
            201);
    product = made.get("id").asString();
    firstSku = made.get("skus").get(0).get("id").asString();
    assertThat(made.get("skus").get(0).get("reorderLevel").asString()).isEqualTo("20.000");
  }

  HttpResponse<String> addSku(String body) throws Exception {
    return send("POST", "/api/v1/products/" + product + "/skus", manager, body, null);
  }

  @Test
  void aManagerAddsAVariantSoldByWeight() throws Exception {
    HttpResponse<String> added =
        addSku(
            "{\"skuCode\":\"DHAL-LOOSE\",\"variantLabel\":\"Loose\",\"baseUnitId\":\"%s\","
                    .formatted(kg)
                + "\"soldByWeight\":true,\"reorderLevel\":\"12.5\"}");

    JsonNode sku = json(added, 201);
    assertThat(sku.get("soldByWeight").asBoolean()).isTrue();
    assertThat(sku.get("reorderLevel").asString()).isEqualTo("12.500");
    assertThat(added.headers().firstValue("ETag")).hasValue("\"0\"");
    JsonNode read = json(send("GET", "/api/v1/products/" + product, pricer, null, null), 200);
    assertThat(read.get("skus")).hasSize(2);
    assertThat(read.get("skus").get(1).get("skuCode").asString()).isEqualTo("DHAL-LOOSE");
    assertThat(audit("sku")).containsExactly("sku.created ", "sku.created ");
  }

  @Test
  void aVariantsCodeIsFreeItsUnitDecimalAndItsLevelNoFinerThanTheUnit() throws Exception {
    JsonNode refused =
        json(
            addSku(
                "{\"skuCode\":\"dhal-1kg\",\"baseUnitId\":\"%s\",\"soldByWeight\":true,\"reorderLevel\":\"2.5\"}"
                    .formatted(strip)),
            400);
    assertThat(refused.get("errors").toString())
        .contains(
            "\"skuCode\"",
            "CODE_TAKEN",
            "\"soldByWeight\"",
            "WEIGHT_UNIT",
            "\"reorderLevel\"",
            "TOO_MANY_DECIMALS");
    assertThat(
            fieldCode(
                json(
                    addSku(
                        "{\"skuCode\":\"X\",\"baseUnitId\":\"%s\"}".formatted(UUID.randomUUID())),
                    400)))
        .isEqualTo("baseUnitId INVALID");
    assertThat(
            addSku(
                    "{\"skuCode\":\"X\",\"baseUnitId\":\"%s\",\"reorderLevel\":\"-1\"}"
                        .formatted(strip))
                .statusCode())
        .isEqualTo(400);
    assertThat(
            send(
                    "POST",
                    "/api/v1/products/" + UUID.randomUUID() + "/skus",
                    manager,
                    "{\"skuCode\":\"X\",\"baseUnitId\":\"%s\"}".formatted(strip),
                    null)
                .statusCode())
        .isEqualTo(404);
  }

  @Test
  void aVariantChangesFromTheVersionReadButKeepsItsUnit() throws Exception {
    String change =
        "{\"skuCode\":\"DHAL-1\",\"variantLabel\":\"1"
            + " kg\",\"soldByWeight\":false,\"reorderLevel\":null,\"archived\":false}";

    HttpResponse<String> changed =
        send("PUT", "/api/v1/skus/" + firstSku, manager, change, "\"0\"");

    JsonNode sku = json(changed, 200);
    assertThat(sku.get("skuCode").asString()).isEqualTo("DHAL-1");
    assertThat(sku.get("reorderLevel").isNull()).isTrue();
    assertThat(sku.get("baseUnitId").asString()).isEqualTo(strip.toString());
    assertThat(changed.headers().firstValue("ETag")).hasValue("\"1\"");
    assertThat(send("PUT", "/api/v1/skus/" + firstSku, manager, change, "\"0\"").statusCode())
        .isEqualTo(412);
    String after =
        WebIntegrationTest.owner
            .sql(
                "select after::text from audit_log where tenant_id = :t and action = 'sku.changed'")
            .param("t", shop.tenant())
            .query(String.class)
            .single();
    assertThat(after).contains("DHAL-1", "1 kg");
  }

  @Test
  void aProductKeepsAtLeastOneActiveSku() throws Exception {
    String archive = "{\"skuCode\":\"DHAL-1KG\",\"soldByWeight\":false,\"archived\":true}";

    assertThat(
            fieldCode(
                json(send("PUT", "/api/v1/skus/" + firstSku, manager, archive, "\"0\""), 400)))
        .isEqualTo("archived LAST_SKU");

    json(addSku("{\"skuCode\":\"DHAL-500\",\"baseUnitId\":\"%s\"}".formatted(strip)), 201);
    JsonNode archived =
        json(send("PUT", "/api/v1/skus/" + firstSku, manager, archive, "\"0\""), 200);
    assertThat(archived.get("archived").asBoolean()).isTrue();
    JsonNode restored =
        json(
            send(
                "PUT",
                "/api/v1/skus/" + firstSku,
                manager,
                "{\"skuCode\":\"DHAL-1KG\",\"soldByWeight\":false,\"archived\":false}",
                "\"1\""),
            200);
    assertThat(restored.get("archived").asBoolean()).isFalse();
  }

  @Test
  void onlyCatalogEditorsAddOrChangeVariants() throws Exception {
    String receiver = tokenFor(person(shop.branch(), "stock.receive"));
    for (String token : new String[] {cashier, pricer, receiver}) {
      assertThat(
              send(
                      "POST",
                      "/api/v1/products/" + product + "/skus",
                      token,
                      "{\"skuCode\":\"X\",\"baseUnitId\":\"%s\"}".formatted(strip),
                      null)
                  .statusCode())
          .isEqualTo(403);
      assertThat(
              send(
                      "PUT",
                      "/api/v1/skus/" + firstSku,
                      token,
                      "{\"skuCode\":\"X\",\"soldByWeight\":false,\"archived\":false}",
                      "\"0\"")
                  .statusCode())
          .isEqualTo(403);
    }
  }
}
