package com.devcity.retailos.catalog.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** CATL-01's brands over HTTP: unique names, archived never deleted, audited, catalog.edit only. */
class BrandsIT extends CatalogWebTest {

  @BeforeEach
  void setUp() {
    aShop();
  }

  @Test
  void aManagerAddsRenamesArchivesAndRestoresBrands() throws Exception {
    HttpResponse<String> made =
        send("POST", "/api/v1/brands", manager, "{\"name\":\" Panadol \"}", null);
    JsonNode panadol = json(made, 201);
    json(send("POST", "/api/v1/brands", manager, "{\"name\":\"Anchor\"}", null), 201);
    String id = panadol.get("id").asString();

    assertThat(made.headers().firstValue("ETag")).hasValue("\"0\"");
    assertThat(names(json(send("GET", "/api/v1/brands", pricer, null, null), 200)))
        .containsExactly("Anchor", "Panadol");

    json(
        send(
            "PUT",
            "/api/v1/brands/" + id,
            manager,
            "{\"name\":\"Panadol Extra\",\"archived\":true}",
            "\"0\""),
        200);
    assertThat(names(json(send("GET", "/api/v1/brands", manager, null, null), 200)))
        .containsExactly("Anchor");
    assertThat(names(json(send("GET", "/api/v1/brands?archived=true", manager, null, null), 200)))
        .containsExactly("Anchor", "Panadol Extra");

    JsonNode restored =
        json(
            send(
                "PUT",
                "/api/v1/brands/" + id,
                manager,
                "{\"name\":\"Panadol Extra\",\"archived\":false}",
                "\"1\""),
            200);
    assertThat(restored.get("archived").asBoolean()).isFalse();
    assertThat(audit("brand"))
        .containsExactly(
            "brand.created Panadol",
            "brand.created Anchor",
            "brand.changed Panadol Extra",
            "brand.changed Panadol Extra");
  }

  @Test
  void namesAreUniqueWhateverTheCaseAndChangesNeedTheVersionRead() throws Exception {
    JsonNode anchor =
        json(send("POST", "/api/v1/brands", manager, "{\"name\":\"Anchor\"}", null), 201);
    json(send("POST", "/api/v1/brands", manager, "{\"name\":\"Maliban\"}", null), 201);
    String id = anchor.get("id").asString();

    assertThat(
            fieldCode(
                json(send("POST", "/api/v1/brands", manager, "{\"name\":\"ANCHOR\"}", null), 400)))
        .isEqualTo("name NAME_TAKEN");
    assertThat(
            fieldCode(
                json(
                    send(
                        "PUT",
                        "/api/v1/brands/" + id,
                        manager,
                        "{\"name\":\"maliban\",\"archived\":false}",
                        "\"0\""),
                    400)))
        .isEqualTo("name NAME_TAKEN");
    json(
        send(
            "PUT",
            "/api/v1/brands/" + id,
            manager,
            "{\"name\":\"anchor\",\"archived\":false}",
            "\"0\""),
        200);
    assertThat(
            send(
                    "PUT",
                    "/api/v1/brands/" + id,
                    manager,
                    "{\"name\":\"X\",\"archived\":false}",
                    "\"0\"")
                .statusCode())
        .isEqualTo(412);
  }

  @Test
  void onlyCatalogEditorsChangeThemAndCashiersCantReadThem() throws Exception {
    JsonNode anchor =
        json(send("POST", "/api/v1/brands", manager, "{\"name\":\"Anchor\"}", null), 201);

    assertThat(send("GET", "/api/v1/brands", cashier, null, null).statusCode()).isEqualTo(403);
    assertThat(send("POST", "/api/v1/brands", cashier, "{\"name\":\"X\"}", null).statusCode())
        .isEqualTo(403);
    assertThat(send("POST", "/api/v1/brands", pricer, "{\"name\":\"X\"}", null).statusCode())
        .isEqualTo(403);
    assertThat(
            send(
                    "PUT",
                    "/api/v1/brands/" + anchor.get("id").asString(),
                    cashier,
                    "{\"name\":\"X\",\"archived\":false}",
                    "\"0\"")
                .statusCode())
        .isEqualTo(403);
  }
}
