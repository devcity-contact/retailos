package com.devcity.retailos.catalog.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * CATL-01's category tree over HTTP, as {@code retailos_app}: two levels in the register's order,
 * archived never deleted, every change audited, and only for {@code catalog.edit}.
 */
class CategoriesIT extends CatalogWebTest {

  @BeforeEach
  void setUp() {
    aShop();
  }

  JsonNode add(String body) throws Exception {
    return json(send("POST", "/api/v1/categories", manager, body, null), 201);
  }

  String id(JsonNode category) {
    return category.get("id").asString();
  }

  @Test
  void aManagerBuildsATreeThatListsInTheRegistersOrder() throws Exception {
    JsonNode pharmacy = add("{\"name\":\" Pharmacy \",\"colour\":\"#1e88e5\"}");
    JsonNode grocery = add("{\"name\":\"Grocery\"}");
    add("{\"name\":\"Pain relief\",\"parentId\":\"" + id(pharmacy) + "\"}");
    add("{\"name\":\"Vitamins\",\"parentId\":\"" + id(pharmacy) + "\"}");
    add("{\"name\":\"Rice\",\"parentId\":\"" + id(grocery) + "\"}");

    assertThat(pharmacy.get("name").asString()).isEqualTo("Pharmacy");
    assertThat(pharmacy.get("colour").asString()).isEqualTo("#1E88E5");
    assertThat(pharmacy.get("sortOrder").asInt()).isZero();
    assertThat(grocery.get("sortOrder").asInt()).isEqualTo(1);
    JsonNode tree = json(send("GET", "/api/v1/categories", pricer, null, null), 200);
    assertThat(names(tree))
        .containsExactly("Pharmacy", "Pain relief", "Vitamins", "Grocery", "Rice");
    assertThat(tree.get(1).get("parentId").asString()).isEqualTo(id(pharmacy));
    assertThat(audit("category")).hasSize(5).first().isEqualTo("category.created Pharmacy");
  }

  @Test
  void namesAreUniqueAmongSiblingsWhateverTheCase() throws Exception {
    JsonNode pharmacy = add("{\"name\":\"Pharmacy\"}");
    JsonNode grocery = add("{\"name\":\"Grocery\"}");
    add("{\"name\":\"Offers\",\"parentId\":\"" + id(pharmacy) + "\"}");

    assertThat(
            fieldCode(
                json(
                    send("POST", "/api/v1/categories", manager, "{\"name\":\"pharmacy\"}", null),
                    400)))
        .isEqualTo("name NAME_TAKEN");
    add("{\"name\":\"Offers\",\"parentId\":\"" + id(grocery) + "\"}");
    json(
        send("POST", "/api/v1/categories", manager, "{\"name\":\"Bad\",\"colour\":\"blue\"}", null),
        400);
  }

  @Test
  void theTreeHasTwoLevels() throws Exception {
    JsonNode pharmacy = add("{\"name\":\"Pharmacy\"}");
    JsonNode grocery = add("{\"name\":\"Grocery\"}");
    JsonNode pain = add("{\"name\":\"Pain relief\",\"parentId\":\"" + id(pharmacy) + "\"}");

    JsonNode tooDeep =
        json(
            send(
                "POST",
                "/api/v1/categories",
                manager,
                "{\"name\":\"Tablets\",\"parentId\":\"" + id(pain) + "\"}",
                null),
            400);
    assertThat(fieldCode(tooDeep)).isEqualTo("parentId INVALID");
    JsonNode hasChildren =
        json(
            send(
                "PUT",
                "/api/v1/categories/" + id(pharmacy),
                manager,
                "{\"name\":\"Pharmacy\",\"parentId\":\"" + id(grocery) + "\",\"archived\":false}",
                "\"0\""),
            400);
    assertThat(fieldCode(hasChildren)).isEqualTo("parentId HAS_SUBCATEGORIES");
  }

  @Test
  void aMoveGoesToTheEndOfTheNewParentAndRaisesTheVersion() throws Exception {
    JsonNode pharmacy = add("{\"name\":\"Pharmacy\"}");
    JsonNode grocery = add("{\"name\":\"Grocery\"}");
    add("{\"name\":\"Rice\",\"parentId\":\"" + id(grocery) + "\"}");
    JsonNode soap = add("{\"name\":\"Soap\",\"parentId\":\"" + id(pharmacy) + "\"}");

    HttpResponse<String> moved =
        send(
            "PUT",
            "/api/v1/categories/" + id(soap),
            manager,
            "{\"name\":\"Soap & shampoo\",\"parentId\":\"" + id(grocery) + "\",\"archived\":false}",
            "\"0\"");

    JsonNode after = json(moved, 200);
    assertThat(after.get("parentId").asString()).isEqualTo(id(grocery));
    assertThat(after.get("sortOrder").asInt()).isEqualTo(1);
    assertThat(moved.headers().firstValue("ETag")).hasValue("\"1\"");
    assertThat(
            send(
                    "PUT",
                    "/api/v1/categories/" + id(soap),
                    manager,
                    "{\"name\":\"Again\",\"archived\":false}",
                    "\"0\"")
                .statusCode())
        .isEqualTo(412);
  }

  @Test
  void archivingHidesACategoryButNotWhileItHasActiveSubcategories() throws Exception {
    JsonNode pharmacy = add("{\"name\":\"Pharmacy\"}");
    JsonNode pain = add("{\"name\":\"Pain relief\",\"parentId\":\"" + id(pharmacy) + "\"}");
    String archive = "{\"name\":\"Pharmacy\",\"archived\":true}";

    assertThat(
            fieldCode(
                json(
                    send("PUT", "/api/v1/categories/" + id(pharmacy), manager, archive, "\"0\""),
                    400)))
        .isEqualTo("archived HAS_SUBCATEGORIES");
    json(
        send(
            "PUT",
            "/api/v1/categories/" + id(pain),
            manager,
            "{\"name\":\"Pain relief\",\"parentId\":\"" + id(pharmacy) + "\",\"archived\":true}",
            "\"0\""),
        200);
    json(send("PUT", "/api/v1/categories/" + id(pharmacy), manager, archive, "\"0\""), 200);

    assertThat(json(send("GET", "/api/v1/categories", manager, null, null), 200)).isEmpty();
    JsonNode all = json(send("GET", "/api/v1/categories?archived=true", manager, null, null), 200);
    assertThat(names(all)).containsExactly("Pharmacy", "Pain relief");
    assertThat(all.get(0).get("archived").asBoolean()).isTrue();
    assertThat(
            fieldCode(
                json(
                    send(
                        "PUT",
                        "/api/v1/categories/" + id(pain),
                        manager,
                        "{\"name\":\"Pain relief\",\"parentId\":\""
                            + id(pharmacy)
                            + "\",\"archived\":false}",
                        "\"1\""),
                    400)))
        .isEqualTo("archived INVALID");
  }

  @Test
  void aNewOrderNeedsEveryActiveSiblingOnce() throws Exception {
    JsonNode a = add("{\"name\":\"Pharmacy\"}");
    JsonNode b = add("{\"name\":\"Grocery\"}");
    JsonNode c = add("{\"name\":\"Dairy\"}");

    json(
        send(
            "PUT",
            "/api/v1/categories/order",
            manager,
            "{\"ids\":[\"" + id(c) + "\",\"" + id(a) + "\",\"" + id(b) + "\"]}",
            null),
        204);

    assertThat(names(json(send("GET", "/api/v1/categories", manager, null, null), 200)))
        .containsExactly("Dairy", "Pharmacy", "Grocery");
    assertThat(
            fieldCode(
                json(
                    send(
                        "PUT",
                        "/api/v1/categories/order",
                        manager,
                        "{\"ids\":[\"" + id(a) + "\",\"" + id(b) + "\"]}",
                        null),
                    400)))
        .isEqualTo("ids INVALID");
    assertThat(audit("category")).last().isEqualTo("category.reordered ");
  }

  @Test
  void onlyCatalogEditorsChangeItAndCashiersCantReadIt() throws Exception {
    JsonNode pharmacy = add("{\"name\":\"Pharmacy\"}");

    assertThat(send("GET", "/api/v1/categories", cashier, null, null).statusCode()).isEqualTo(403);
    assertThat(
            send("POST", "/api/v1/categories", cashier, "{\"name\":\"Grocery\"}", null)
                .statusCode())
        .isEqualTo(403);
    assertThat(
            send("POST", "/api/v1/categories", pricer, "{\"name\":\"Grocery\"}", null).statusCode())
        .isEqualTo(403);
    assertThat(
            send(
                    "PUT",
                    "/api/v1/categories/" + id(pharmacy),
                    cashier,
                    "{\"name\":\"X\",\"archived\":false}",
                    "\"0\"")
                .statusCode())
        .isEqualTo(403);
    assertThat(
            send(
                    "PUT",
                    "/api/v1/categories/order",
                    cashier,
                    "{\"ids\":[\"" + id(pharmacy) + "\"]}",
                    null)
                .statusCode())
        .isEqualTo(403);
  }

  @Test
  void anotherShopSeesNoneOfThem() throws Exception {
    JsonNode pharmacy = add("{\"name\":\"Pharmacy\"}");
    String ours = manager;

    aShop();

    assertThat(json(send("GET", "/api/v1/categories", manager, null, null), 200)).isEmpty();
    assertThat(
            send(
                    "PUT",
                    "/api/v1/categories/" + id(pharmacy),
                    manager,
                    "{\"name\":\"Mine\",\"archived\":false}",
                    "\"0\"")
                .statusCode())
        .isEqualTo(404);
    assertThat(names(json(send("GET", "/api/v1/categories", ours, null, null), 200)))
        .containsExactly("Pharmacy");
  }
}
