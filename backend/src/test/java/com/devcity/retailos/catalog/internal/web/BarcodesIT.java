package com.devcity.retailos.catalog.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * CATL-05 over HTTP: several barcodes per SKU, on its base unit or a pack, each checked for its
 * type and check digit and unique in the shop; found by scanning in any GS1 form; audited, added
 * and removed only with catalog.edit. CATL-06: a whole scan, a 2D code or a scale label, is read
 * and found.
 */
class BarcodesIT extends CatalogWebTest {

  String product;
  String sku;
  UUID strip;
  UUID box;

  @BeforeEach
  void setUp() throws Exception {
    aShop();
    strip = shop.unit();
    box =
        WebIntegrationTest.owner
            .sql(
                "insert into unit (tenant_id, name, symbol, decimals) values (:t, 'Box', 'box', 0)"
                    + " returning id")
            .param("t", shop.tenant())
            .query(UUID.class)
            .single();
    JsonNode made =
        json(
            send(
                "POST",
                "/api/v1/products",
                manager,
                ("{\"name\":\"Panadol\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":true,"
                     + "\"sku\":{\"skuCode\":\"PAN-500\",\"baseUnitId\":\"%s\","
                     + "\"barcode\":{\"code\":\"4791234567891\",\"type\":\"EAN13\"}}}")
                    .formatted(shop.category(), shop.taxRate(), strip),
                null),
            201);
    product = made.get("id").asString();
    sku = made.get("skus").get(0).get("id").asString();
    assertThat(made.get("skus").get(0).get("barcodes").toString())
        .contains("4791234567891", "EAN13");
  }

  HttpResponse<String> add(String body) throws Exception {
    return send("POST", "/api/v1/skus/" + sku + "/barcodes", manager, body, null);
  }

  @Test
  void anSkuHasSeveralBarcodesOneOnAPack() throws Exception {
    json(
        send(
            "PUT",
            "/api/v1/skus/" + sku + "/unit-conversions",
            manager,
            "{\"packs\":[{\"unitId\":\"%s\",\"factor\":\"10\"}]}".formatted(box),
            "\"0\""),
        200);

    JsonNode onBox =
        json(
            add(
                "{\"code\":\"09501101020917\",\"type\":\"GS1_DM\",\"unitId\":\"%s\"}"
                    .formatted(box)),
            201);
    JsonNode upc = json(add("{\"code\":\" 036000291452 \",\"type\":\"EAN13\"}"), 201);

    assertThat(onBox.get("unitId").asString()).isEqualTo(box.toString());
    assertThat(upc.get("code").asString()).isEqualTo("0036000291452");
    assertThat(upc.get("unitId").isNull()).isTrue();
    JsonNode read = json(send("GET", "/api/v1/products/" + product, pricer, null, null), 200);
    assertThat(read.get("skus").get(0).get("barcodes")).hasSize(3);
    JsonNode listed =
        json(send("GET", "/api/v1/products?q=0036000291452", manager, null, null), 200);
    assertThat(listed.get("items")).hasSize(1);
    assertThat(listed.get("items").get(0).get("skus").get(0).get("barcodes")).hasSize(3);
    assertThat(audit("barcode"))
        .containsExactly("barcode.added ", "barcode.added ", "barcode.added ");
  }

  @Test
  void aBarcodeFitsItsTypeAndIsFreeInTheShop() throws Exception {
    assertThat(fieldCode(json(add("{\"code\":\"4791234567892\",\"type\":\"EAN13\"}"), 400)))
        .isEqualTo("code CHECK_DIGIT");
    assertThat(fieldCode(json(add("{\"code\":\"47912\",\"type\":\"EAN13\"}"), 400)))
        .isEqualTo("code BARCODE_FORMAT");
    // The same number as the SKU's EAN-13, as the GTIN-14 of a 2D code.
    JsonNode taken = json(add("{\"code\":\"04791234567891\",\"type\":\"GS1_DM\"}"), 400);
    assertThat(fieldCode(taken)).isEqualTo("code BARCODE_TAKEN");
    assertThat(taken.get("errors").get(0).get("message").asString())
        .isEqualTo("Already used by Panadol (PAN-500)");
    // Not one of the SKU's packs.
    assertThat(
            fieldCode(
                json(
                    add(
                        "{\"code\":\"MP-1\",\"type\":\"INTERNAL\",\"unitId\":\"%s\"}"
                            .formatted(box)),
                    400)))
        .isEqualTo("unitId INVALID");
    assertThat(add("{\"code\":\"1\",\"type\":\"QR\"}").statusCode()).isEqualTo(400);
    assertThat(
            send(
                    "POST",
                    "/api/v1/skus/" + UUID.randomUUID() + "/barcodes",
                    manager,
                    "{\"code\":\"1\",\"type\":\"PLU\"}",
                    null)
                .statusCode())
        .isEqualTo(404);
    // A new variant's first barcode is checked the same way, under barcode.
    assertThat(
            fieldCode(
                json(
                    send(
                        "POST",
                        "/api/v1/products/" + product + "/skus",
                        manager,
                        ("{\"skuCode\":\"PAN-1000\",\"baseUnitId\":\"%s\","
                                + "\"barcode\":{\"code\":\"4791234567891\",\"type\":\"EAN13\"}}")
                            .formatted(strip),
                        null),
                    400)))
        .isEqualTo("barcode.code BARCODE_TAKEN");
  }

  @Test
  void aScanFindsTheSkuInAnyGs1Form() throws Exception {
    JsonNode found = json(send("GET", "/api/v1/barcodes/04791234567891", manager, null, null), 200);

    assertThat(found.get("barcode").get("code").asString()).isEqualTo("4791234567891");
    assertThat(found.get("productName").asString()).isEqualTo("Panadol");
    assertThat(found.get("batchTracked").asBoolean()).isTrue();
    assertThat(found.get("sku").get("skuCode").asString()).isEqualTo("PAN-500");
    String receiver = tokenFor(person(shop.branch(), "stock.receive"));
    assertThat(send("GET", "/api/v1/barcodes/4791234567891", receiver, null, null).statusCode())
        .isEqualTo(200);
    assertThat(send("GET", "/api/v1/barcodes/4791234567884", manager, null, null).statusCode())
        .isEqualTo(404);
  }

  JsonNode read(String data, int status) throws Exception {
    return json(
        send(
            "POST",
            "/api/v1/barcodes/read",
            manager,
            "{\"data\":\"" + data.replace("\u001d", "\\u001d") + "\"}",
            null),
        status);
  }

  /** CATL-06, US-05, F-204: a whole 2D code finds its GTIN and brings batch, expiry and serial. */
  @Test
  void aWhole2dCodeIsReadWithItsBatchAndExpiry() throws Exception {
    JsonNode scan = read("]d2010479123456789117270930" + "10A123\u001d21SN0001", 200);

    assertThat(scan.get("kind").asString()).isEqualTo("GS1");
    assertThat(scan.get("code").asString()).isEqualTo("04791234567891");
    assertThat(scan.get("batch").asString()).isEqualTo("A123");
    assertThat(scan.get("expiry").asString()).isEqualTo("2027-09-30");
    assertThat(scan.get("serial").asString()).isEqualTo("SN0001");
    assertThat(scan.get("ais").get("17").asString()).isEqualTo("270930");
    assertThat(scan.get("match").get("barcode").get("code").asString()).isEqualTo("4791234567891");
    assertThat(scan.get("match").get("sku").get("skuCode").asString()).isEqualTo("PAN-500");

    JsonNode unknown = read("(01)09501101020917(10)B7", 200);
    assertThat(unknown.get("gtin").asString()).isEqualTo("09501101020917");
    assertThat(unknown.get("match").isNull()).isTrue();
    assertThat(fieldCode(read("(01)04791234567892(10)A1", 400))).isEqualTo("data CHECK_DIGIT");
    assertThat(fieldCode(read("(01)04791234567891(17)271301", 400)))
        .isEqualTo("data BARCODE_FORMAT");
  }

  /** CATL-06, US-07, F-704: a scale's label finds its PLU and brings the weight. */
  @Test
  void aScaleLabelIsReadWithItsWeight() throws Exception {
    json(add("{\"code\":\"1234\",\"type\":\"PLU\"}"), 201);

    JsonNode scan = read("2001234012508", 200);

    assertThat(scan.get("kind").asString()).isEqualTo("WEIGHT");
    assertThat(scan.get("code").asString()).isEqualTo("01234");
    assertThat(scan.get("quantity").asString()).isEqualTo("1.250");
    assertThat(scan.get("price").isNull()).isTrue();
    assertThat(scan.get("match").get("barcode").get("code").asString()).isEqualTo("1234");
    assertThat(read("201234012504", 200).get("quantity").asString()).isEqualTo("1.250");
    assertThat(fieldCode(read("2001234012509", 400))).isEqualTo("data CHECK_DIGIT");
  }

  /** CATL-06: a code the shop has wins; anything else is a plain code it doesn't have. */
  @Test
  void aPlainScanFindsTheShopsOwnCodeFirst() throws Exception {
    json(add("{\"code\":\"2001234012508\",\"type\":\"EAN13\"}"), 201);

    JsonNode own = read("2001234012508", 200);
    JsonNode plain = read("04791234567891", 200);
    JsonNode none = read("BOX-X", 200);

    assertThat(own.get("kind").asString()).isEqualTo("PLAIN");
    assertThat(own.get("quantity").isNull()).isTrue();
    assertThat(own.get("match").get("barcode").get("code").asString()).isEqualTo("2001234012508");
    assertThat(plain.get("match").get("barcode").get("code").asString()).isEqualTo("4791234567891");
    assertThat(none.get("kind").asString()).isEqualTo("PLAIN");
    assertThat(none.get("match").isNull()).isTrue();
  }

  /** CATL-06: scanning a whole 2D code onto an SKU keeps only its GTIN. */
  @Test
  void aWhole2dCodeAddedKeepsItsGtin() throws Exception {
    JsonNode made =
        json(add("{\"code\":\"(01)09501101020917(17)270930(10)A123\",\"type\":\"GS1_DM\"}"), 201);

    assertThat(made.get("code").asString()).isEqualTo("09501101020917");
    assertThat(fieldCode(json(add("{\"code\":\"(10)A123\",\"type\":\"GS1_DM\"}"), 400)))
        .isEqualTo("code BARCODE_FORMAT");
  }

  @Test
  void aBarcodeIsRemovedAndAPackWithOneStays() throws Exception {
    json(
        send(
            "PUT",
            "/api/v1/skus/" + sku + "/unit-conversions",
            manager,
            "{\"packs\":[{\"unitId\":\"%s\",\"factor\":\"10\"}]}".formatted(box),
            "\"0\""),
        200);
    json(add("{\"code\":\"BOX-PAN\",\"type\":\"INTERNAL\",\"unitId\":\"%s\"}".formatted(box)), 201);

    JsonNode kept =
        json(
            send(
                "PUT",
                "/api/v1/skus/" + sku + "/unit-conversions",
                manager,
                "{\"packs\":[]}",
                "\"1\""),
            400);
    assertThat(fieldCode(kept)).isEqualTo("packs PACK_HAS_BARCODE");

    assertThat(
            send("DELETE", "/api/v1/skus/" + sku + "/barcodes/BOX-PAN", manager, null, null)
                .statusCode())
        .isEqualTo(204);
    assertThat(
            send("DELETE", "/api/v1/skus/" + sku + "/barcodes/BOX-PAN", manager, null, null)
                .statusCode())
        .isEqualTo(404);
    assertThat(send("GET", "/api/v1/barcodes/BOX-PAN", manager, null, null).statusCode())
        .isEqualTo(404);
    String before =
        WebIntegrationTest.owner
            .sql(
                "select before::text from audit_log where tenant_id = :t"
                    + " and action = 'barcode.removed'")
            .param("t", shop.tenant())
            .query(String.class)
            .single();
    assertThat(before).contains("BOX-PAN", "Box", "PAN-500");
  }

  @Test
  void onlyCatalogEditorsAddOrRemoveBarcodes() throws Exception {
    String receiver = tokenFor(person(shop.branch(), "stock.receive"));
    for (String token : new String[] {cashier, pricer, receiver}) {
      assertThat(
              send(
                      "POST",
                      "/api/v1/skus/" + sku + "/barcodes",
                      token,
                      "{\"code\":\"7\",\"type\":\"PLU\"}",
                      null)
                  .statusCode())
          .isEqualTo(403);
      assertThat(
              send("DELETE", "/api/v1/skus/" + sku + "/barcodes/4791234567891", token, null, null)
                  .statusCode())
          .isEqualTo(403);
    }
    assertThat(send("GET", "/api/v1/barcodes/4791234567891", cashier, null, null).statusCode())
        .isEqualTo(403);
    String readBody = "{\"data\":\"4791234567891\"}";
    assertThat(send("POST", "/api/v1/barcodes/read", cashier, readBody, null).statusCode())
        .isEqualTo(403);
    assertThat(send("POST", "/api/v1/barcodes/read", receiver, readBody, null).statusCode())
        .isEqualTo(200);
  }
}
