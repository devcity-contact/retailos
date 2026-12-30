package com.devcity.retailos.catalog.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.testdata.TestProduct;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * CATL-02 over HTTP: units of measure, which keep their decimals once stock is kept in them, and an
 * SKU's packs, which convert to its base unit, saved from the SKU's version and audited.
 */
class UnitsIT extends CatalogWebTest {

  @BeforeEach
  void setUp() {
    aShop();
  }

  JsonNode addUnit(String name, String symbol, int decimals) throws Exception {
    return json(
        send(
            "POST",
            "/api/v1/units",
            manager,
            "{\"name\":\""
                + name
                + "\",\"symbol\":\""
                + symbol
                + "\",\"decimals\":"
                + decimals
                + "}",
            null),
        201);
  }

  @Test
  void aManagerAddsAndChangesUnitsThatAreListedByName() throws Exception {
    JsonNode kg = addUnit(" Kilogram ", "kg", 3);
    addUnit("Bottle", "btl", 0);

    assertThat(kg.get("name").asString()).isEqualTo("Kilogram");
    assertThat(kg.get("inUse").asBoolean()).isFalse();
    assertThat(names(json(send("GET", "/api/v1/units", pricer, null, null), 200)))
        .containsExactly("Bottle", "Kilogram");

    String id = kg.get("id").asString();
    HttpResponse<String> changed =
        send(
            "PUT",
            "/api/v1/units/" + id,
            manager,
            "{\"name\":\"Kilo\",\"symbol\":\"kg\",\"decimals\":2,\"archived\":false}",
            "\"0\"");
    assertThat(json(changed, 200).get("decimals").asInt()).isEqualTo(2);
    assertThat(changed.headers().firstValue("ETag")).hasValue("\"1\"");
    assertThat(
            send(
                    "PUT",
                    "/api/v1/units/" + id,
                    manager,
                    "{\"name\":\"Again\",\"symbol\":\"kg\",\"decimals\":2,\"archived\":false}",
                    "\"0\"")
                .statusCode())
        .isEqualTo(412);
    assertThat(
            fieldCode(
                json(
                    send(
                        "POST",
                        "/api/v1/units",
                        manager,
                        "{\"name\":\"bottle\",\"symbol\":\"b\",\"decimals\":0}",
                        null),
                    400)))
        .isEqualTo("name NAME_TAKEN");
    json(
        send(
            "POST",
            "/api/v1/units",
            manager,
            "{\"name\":\"Tonne\",\"symbol\":\"t\",\"decimals\":4}",
            null),
        400);
    assertThat(audit("unit"))
        .containsExactly("unit.created Kilogram", "unit.created Bottle", "unit.changed Kilo");
  }

  @Test
  void aUnitStockIsKeptInKeepsItsDecimalsButCanBeArchived() throws Exception {
    TestProduct paracetamol = shop.product("Paracetamol 500mg").create();
    String strip = shop.unit().toString();

    JsonNode listed = json(send("GET", "/api/v1/units", manager, null, null), 200);
    assertThat(listed.get(0).get("inUse").asBoolean()).isTrue();
    assertThat(
            fieldCode(
                json(
                    send(
                        "PUT",
                        "/api/v1/units/" + strip,
                        manager,
                        "{\"name\":\"Strip\",\"symbol\":\"str\",\"decimals\":1,\"archived\":false}",
                        "\"0\""),
                    400)))
        .isEqualTo("decimals UNIT_IN_USE");

    json(
        send(
            "PUT",
            "/api/v1/units/" + strip,
            manager,
            "{\"name\":\"Strip of 10\",\"symbol\":\"str\",\"decimals\":0,\"archived\":true}",
            "\"0\""),
        200);
    assertThat(json(send("GET", "/api/v1/units", manager, null, null), 200)).isEmpty();
    assertThat(names(json(send("GET", "/api/v1/units?archived=true", manager, null, null), 200)))
        .containsExactly("Strip of 10");
    assertThat(paracetamol.unit().toString()).isEqualTo(strip);
  }

  @Test
  void anSkusPacksConvertToItsBaseUnitAndAreSavedFromItsVersion() throws Exception {
    TestProduct paracetamol = shop.product("Paracetamol 500mg").create();
    String path = "/api/v1/skus/" + paracetamol.sku() + "/unit-conversions";
    String box = addUnit("Box", "box", 0).get("id").asString();
    String carton = addUnit("Carton", "ctn", 0).get("id").asString();

    HttpResponse<String> read = send("GET", path, pricer, null, null);
    JsonNode none = json(read, 200);
    assertThat(none.get("packs")).isEmpty();
    assertThat(none.get("baseUnitId").asString()).isEqualTo(paracetamol.unit().toString());
    String etag = read.headers().firstValue("ETag").orElseThrow();

    HttpResponse<String> saved =
        send(
            "PUT",
            path,
            manager,
            "{\"packs\":[{\"unitId\":\""
                + box
                + "\",\"factor\":\"10\"},{\"unitId\":\""
                + carton
                + "\",\"factor\":\"200\"}]}",
            etag);

    JsonNode packs = json(saved, 200);
    assertThat(packs.get("packs")).hasSize(2);
    assertThat(packs.get("packs").get(0).get("factor").asString()).isEqualTo("10.000");
    assertThat(saved.headers().firstValue("ETag")).isNotEqualTo(java.util.Optional.of(etag));
    assertThat(send("PUT", path, manager, "{\"packs\":[]}", etag).statusCode()).isEqualTo(412);
    assertThat(audit("sku")).containsExactly("sku.packs_changed ");
    String packsAudit =
        WebIntegrationTest.owner
            .sql("select after::text from audit_log where tenant_id = :t and entity = 'sku'")
            .param("t", shop.tenant())
            .query(String.class)
            .single();
    assertThat(packsAudit).contains("Box = 10", "Carton = 200");
  }

  @Test
  void aPackIsAnotherActiveUnitOnceAndAsFineAsTheBaseUnit() throws Exception {
    TestProduct paracetamol = shop.product("Paracetamol 500mg").create();
    String path = "/api/v1/skus/" + paracetamol.sku() + "/unit-conversions";
    String box = addUnit("Box", "box", 0).get("id").asString();
    String base = paracetamol.unit().toString();
    String etag = send("GET", path, manager, null, null).headers().firstValue("ETag").orElseThrow();

    JsonNode refused =
        json(
            send(
                "PUT",
                path,
                manager,
                "{\"packs\":[{\"unitId\":\""
                    + box
                    + "\",\"factor\":\"2.5\"},{\"unitId\":\""
                    + box
                    + "\",\"factor\":\"5\"},{\"unitId\":\""
                    + base
                    + "\",\"factor\":\"1\"}]}",
                etag),
            400);

    assertThat(refused.get("errors").toString())
        .contains("packs[0].factor", "TOO_MANY_DECIMALS", "packs[1].unitId", "packs[2].unitId");
    json(
        send(
            "PUT",
            path,
            manager,
            "{\"packs\":[{\"unitId\":\"" + box + "\",\"factor\":\"0\"}]}",
            etag),
        400);
    assertThat(
            send(
                    "GET",
                    "/api/v1/skus/" + UUID.randomUUID() + "/unit-conversions",
                    manager,
                    null,
                    null)
                .statusCode())
        .isEqualTo(404);
  }

  @Test
  void onlyCatalogEditorsChangeThemAndCashiersCantReadThem() throws Exception {
    TestProduct paracetamol = shop.product("Paracetamol 500mg").create();
    String path = "/api/v1/skus/" + paracetamol.sku() + "/unit-conversions";
    String receiver = tokenFor(person(shop.branch(), "stock.receive"));

    assertThat(send("GET", "/api/v1/units", receiver, null, null).statusCode()).isEqualTo(200);
    assertThat(send("GET", path, receiver, null, null).statusCode()).isEqualTo(200);
    assertThat(send("GET", "/api/v1/units", cashier, null, null).statusCode()).isEqualTo(403);
    assertThat(send("GET", path, cashier, null, null).statusCode()).isEqualTo(403);
    for (String token : new String[] {cashier, pricer, receiver}) {
      assertThat(
              send(
                      "POST",
                      "/api/v1/units",
                      token,
                      "{\"name\":\"Tray\",\"symbol\":\"tr\",\"decimals\":0}",
                      null)
                  .statusCode())
          .isEqualTo(403);
      assertThat(send("PUT", path, token, "{\"packs\":[]}", "\"0\"").statusCode()).isEqualTo(403);
      assertThat(
              send(
                      "PUT",
                      "/api/v1/units/" + shop.unit(),
                      token,
                      "{\"name\":\"X\",\"symbol\":\"x\",\"decimals\":0,\"archived\":false}",
                      "\"0\"")
                  .statusCode())
          .isEqualTo(403);
    }
  }
}
