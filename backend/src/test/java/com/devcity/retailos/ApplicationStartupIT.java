package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** SET-03: the application starts against an empty PostgreSQL 18 and serves requests on virtual threads. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@Import(ApplicationStartupIT.ThreadProbe.class)
class ApplicationStartupIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    JdbcClient jdbc;

    @LocalServerPort
    int port;

    @Test
    void startsAgainstAnEmptyPostgres18Database() {
        String version = jdbc.sql("show server_version").query(String.class).single();
        Integer tables = jdbc.sql("select count(*) from information_schema.tables where table_schema = 'public'")
                .query(Integer.class)
                .single();

        assertThat(version).startsWith("18");
        assertThat(tables).isZero();
    }

    @Test
    void handlesRequestsOnVirtualThreads() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/test/thread")).build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo("virtual=true");
        }
    }

    /** Test-only endpoint that reports the kind of thread serving the request. */
    @TestConfiguration
    @RestController
    static class ThreadProbe {

        @GetMapping("/test/thread")
        String thread() {
            return "virtual=" + Thread.currentThread().isVirtual();
        }
    }
}
