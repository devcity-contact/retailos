package com.devcity.retailos.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.devcity.retailos.platform.error.ProblemMvc;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;

/**
 * CORE-07: a resource's ETag comes from its version, an update needs If-Match, and a stale or
 * missing one is refused with Problem Details, so two people can't overwrite each other.
 */
class OptimisticLockingTest {

  /** One price list at version 3, standing in for a table with a version column. */
  @RestController
  static class PriceListController {

    private final AtomicLong version = new AtomicLong(3);
    private volatile String name = "Retail";

    @GetMapping("/test/price-lists/1")
    ResponseEntity<Map<String, String>> read() {
      return ETags.ok(Map.of("name", name), version.get());
    }

    @PutMapping("/test/price-lists/1")
    ResponseEntity<Map<String, String>> rename(
        @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
        @RequestBody Map<String, String> change) {
      expected.check(version.get());
      name = change.get("name");
      return ETags.ok(Map.of("name", name), version.incrementAndGet());
    }

    /** The conditional UPDATE found the row changed after the check. */
    @PutMapping("/test/price-lists/2")
    String raced(@RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected) {
      throw new OptimisticLockingFailureException("price_list 2 was changed");
    }
  }

  final WebApplicationContextRunner runner = ProblemMvc.runner(PriceListController.class);

  /** Runs requests one after another against the same controller. */
  void session(Exchange exchange) {
    runner.run(context -> {
      MockMvc mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
      exchange.run(request -> mvc.perform(request).andReturn().getResponse());
    });
  }

  interface Client {
    MockHttpServletResponse send(RequestBuilder request) throws Exception;
  }

  interface Exchange {
    void run(Client client) throws Exception;
  }

  static RequestBuilder rename(String ifMatch, String name) {
    var request =
        put("/test/price-lists/1")
            .contentType("application/json")
            .content("{\"name\": \"" + name + "\"}");
    return ifMatch == null ? request : request.header(HttpHeaders.IF_MATCH, ifMatch);
  }

  static String code(MockHttpServletResponse response) {
    return ProblemMvc.body(response).get("code").asString();
  }

  @Test
  void aReadCarriesTheVersionAsETag() {
    session(client -> {
      MockHttpServletResponse read = client.send(get("/test/price-lists/1"));

      assertThat(read.getStatus()).isEqualTo(200);
      assertThat(read.getHeader(HttpHeaders.ETAG)).isEqualTo("\"3\"");
    });
  }

  @Test
  void anUpdateWithTheCurrentETagWinsAndGetsTheNextOne() {
    session(client -> {
      String etag = client.send(get("/test/price-lists/1")).getHeader(HttpHeaders.ETAG);

      MockHttpServletResponse updated = client.send(rename(etag, "Wholesale"));

      assertThat(updated.getStatus()).isEqualTo(200);
      assertThat(updated.getHeader(HttpHeaders.ETAG)).isEqualTo("\"4\"");
      assertThat(ProblemMvc.body(updated).get("name").asString()).isEqualTo("Wholesale");
    });
  }

  @Test
  void theSecondOfTwoEditorsGets412AndKeepsTheFirstChange() {
    session(client -> {
      String ama = client.send(get("/test/price-lists/1")).getHeader(HttpHeaders.ETAG);
      String kumar = client.send(get("/test/price-lists/1")).getHeader(HttpHeaders.ETAG);

      assertThat(client.send(rename(ama, "Wholesale")).getStatus()).isEqualTo(200);
      MockHttpServletResponse late = client.send(rename(kumar, "Staff"));

      assertThat(late.getStatus()).isEqualTo(412);
      assertThat(late.getContentType()).isEqualTo("application/problem+json");
      JsonNode problem = ProblemMvc.body(late);
      assertThat(problem.get("code").asString()).isEqualTo("REQ-006");
      assertThat(problem.get("title").asString()).isEqualTo("Changed by someone else");
      MockHttpServletResponse now = client.send(get("/test/price-lists/1"));
      assertThat(ProblemMvc.body(now).get("name").asString()).isEqualTo("Wholesale");
      assertThat(now.getHeader(HttpHeaders.ETAG)).isEqualTo("\"4\"");
    });
  }

  @Test
  void anUpdateWithoutIfMatchIs428() {
    session(client -> {
      MockHttpServletResponse response = client.send(rename(null, "Staff"));

      assertThat(response.getStatus()).isEqualTo(428);
      assertThat(code(response)).isEqualTo("REQ-007");
    });
  }

  @ParameterizedTest(name = "If-Match: {0}")
  @ValueSource(strings = {"*", "3", "W/\"3\""})
  void anIfMatchThatIsNotOneStrongETagIsAFieldError(String ifMatch) {
    session(client -> {
      MockHttpServletResponse response = client.send(rename(ifMatch, "Staff"));

      assertThat(response.getStatus()).isEqualTo(400);
      JsonNode error = ProblemMvc.body(response).get("errors").get(0);
      assertThat(error.get("field").asString()).isEqualTo("If-Match");
      assertThat(error.get("code").asString()).isEqualTo("INVALID");
    });
  }

  @Test
  void aRaceCaughtByTheConditionalUpdateIs412Too() {
    session(client -> {
      MockHttpServletResponse response =
          client.send(put("/test/price-lists/2").header(HttpHeaders.IF_MATCH, "\"3\""));

      assertThat(response.getStatus()).isEqualTo(412);
      assertThat(code(response)).isEqualTo("REQ-006");
      assertThat(response.getContentAsString()).doesNotContain("price_list");
    });
  }

  @Test
  void theMessagesAreTranslated() {
    session(client -> {
      MockHttpServletResponse response =
          client.send(
              put("/test/price-lists/2")
                  .header(HttpHeaders.IF_MATCH, "\"3\"")
                  .header("Accept-Language", "ta"));

      assertThat(ProblemMvc.body(response).get("title").asString())
          .isEqualTo("வேறொருவர் மாற்றியுள்ளார்");
    });
  }
}
