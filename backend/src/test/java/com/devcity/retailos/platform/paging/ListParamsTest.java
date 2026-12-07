package com.devcity.retailos.platform.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.devcity.retailos.platform.error.ProblemMvc;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * CORE-06: a list endpoint reads {@code limit}, {@code cursor}, {@code sort}, {@code from}, {@code
 * to} and {@code branchId} the same way everywhere, refuses bad values with field errors, and
 * answers {@code {"items": […], "nextCursor": …}}.
 */
class ListParamsTest {

  record Sale(UUID id, Instant completedAt, String receiptNo) {}

  static final Sorting<Sale> SORTING =
      Sorting.of(Sale.class)
          .field("completedAt", "s.completed_at", Instant.class, Sale::completedAt)
          .field("receiptNo", "s.receipt_no", String.class, Sale::receiptNo)
          .tieBreaker("id", "s.id", UUID.class, Sale::id)
          .defaultSort("-completedAt");

  /** Five sales, newest first, standing in for a table. */
  static final List<Sale> SALES = new ArrayList<>();

  static {
    for (int n = 5; n >= 1; n--) {
      SALES.add(
          new Sale(
              UUID.fromString("0193f6c2-0000-7000-8000-00000000000" + n),
              Instant.parse("2026-11-19T04:00:0" + n + "Z"),
              "CMB01-R02-00000" + n));
    }
  }

  @RestController
  static class SaleController {

    /** Echoes what was read, so the test can see the shared parsing. */
    @GetMapping("/test/params")
    Map<String, Object> params(
        @Valid PageParams page,
        @Valid Period period,
        @RequestParam(required = false) UUID branchId) {
      PageQuery<Sale> query = SORTING.query(page);
      Map<String, Object> read = new LinkedHashMap<>();
      read.put("limit", query.limit());
      read.put("sort", query.sort());
      read.put("from", String.valueOf(period.from()));
      read.put("to", String.valueOf(period.to()));
      read.put("branchId", String.valueOf(branchId));
      return read;
    }

    /** Pages through the five sales, newest first, as a repository would. */
    @GetMapping("/test/sales")
    Page<Sale> sales(@Valid PageParams page) {
      PageQuery<Sale> query = SORTING.query(page);
      List<Sale> after =
          query.isFirstPage()
              ? SALES
              : SALES.stream()
                  .filter(sale -> sale.completedAt().isBefore((Instant) query.afterValues().get(0)))
                  .toList();
      return query.page(after.stream().limit(query.fetchSize()).toList());
    }
  }

  final WebApplicationContextRunner runner = ProblemMvc.runner(SaleController.class);

  JsonNode getJson(String path, int status) {
    JsonNode[] body = new JsonNode[1];
    ProblemMvc.call(
        runner,
        get(path),
        response -> {
          assertThat(response.getStatus()).as(path).isEqualTo(status);
          body[0] = ProblemMvc.body(response);
        });
    return body[0];
  }

  @Test
  void readsEveryParameterOnce() {
    JsonNode read =
        getJson(
            "/test/params?limit=20&sort=receiptNo&from=2026-11-01&to=2026-11-30"
                + "&branchId=0193f6c2-0000-7000-8000-0000000000b1",
            200);

    assertThat(read.toString())
        .isEqualTo(
            "{\"limit\":20,\"sort\":\"receiptNo,id\",\"from\":\"2026-11-01\","
                + "\"to\":\"2026-11-30\",\"branchId\":\"0193f6c2-0000-7000-8000-0000000000b1\"}");
  }

  @Test
  void everyParameterIsOptional() {
    JsonNode read = getJson("/test/params", 200);

    assertThat(read.get("limit").asInt()).isEqualTo(50);
    assertThat(read.get("sort").asString()).isEqualTo("-completedAt,-id");
    assertThat(read.get("from").asString()).isEqualTo("null");
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "limit=0                      | limit    | TOO_SMALL | Must be at least 1",
        "limit=500                    | limit    | TOO_BIG   | Must be at most 200",
        "limit=ten                    | limit    | INVALID   | Check this value",
        "sort=price                   | sort     | INVALID   | Check this value",
        "cursor=abc                   | cursor   | INVALID   | Check this value",
        "from=2026-11-30&to=2026-11-01 | to      | INVALID   | Check this value",
        "from=30/11/2026              | from     | INVALID   | Check this value",
        "branchId=CMB01               | branchId | INVALID   | Check this value"
      })
  void refusesABadValueWithAFieldError(String query, String field, String code, String message) {
    JsonNode problem = getJson("/test/params?" + query, 400);

    assertThat(problem.get("code").asString()).isEqualTo("VAL-001");
    assertThat(problem.get("errors")).hasSize(1);
    JsonNode error = problem.get("errors").get(0);
    assertThat(error.get("field").asString()).isEqualTo(field);
    assertThat(error.get("code").asString()).isEqualTo(code);
    assertThat(error.get("message").asString()).isEqualTo(message);
  }

  @Test
  void pagesThroughTheListWithNextCursor() {
    List<String> seen = new ArrayList<>();
    String path = "/test/sales?limit=2";
    int pages = 0;
    while (path != null) {
      JsonNode page = getJson(path, 200);
      page.get("items").forEach(item -> seen.add(item.get("receiptNo").asString()));
      JsonNode next = page.get("nextCursor");
      path = next.isNull() ? null : "/test/sales?limit=2&cursor=" + next.asString();
      pages++;
    }

    assertThat(pages).isEqualTo(3);
    assertThat(seen)
        .containsExactly(
            "CMB01-R02-000005",
            "CMB01-R02-000004",
            "CMB01-R02-000003",
            "CMB01-R02-000002",
            "CMB01-R02-000001");
  }

  @Test
  void theLastPageSaysSoWithANullCursor() {
    JsonNode page = getJson("/test/sales?limit=10", 200);

    assertThat(page.get("items")).hasSize(5);
    assertThat(page.has("nextCursor")).isTrue();
    assertThat(page.get("nextCursor").isNull()).isTrue();
  }
}
