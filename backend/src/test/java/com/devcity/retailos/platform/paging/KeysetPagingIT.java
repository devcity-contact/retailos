package com.devcity.retailos.platform.paging;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * CORE-06: keyset paging against PostgreSQL 18. Reading page after page in any sort gives every row
 * exactly once, in the same order as one query for all of them, ties included; and a row added
 * between two pages doesn't shift the next page.
 */
@Testcontainers
class KeysetPagingIT {

  @Container static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  record Sale(UUID id, Instant completedAt, String receiptNo, BigDecimal total) {}

  static final Sorting<Sale> SORTING =
      Sorting.of(Sale.class)
          .field("completedAt", "s.completed_at", Instant.class, Sale::completedAt)
          .field("receiptNo", "s.receipt_no", String.class, Sale::receiptNo)
          .field("total", "s.grand_total", BigDecimal.class, Sale::total)
          .tieBreaker("id", "s.id", UUID.class, Sale::id)
          .defaultSort("-completedAt");

  static JdbcClient jdbc;

  @BeforeAll
  static void connect() {
    jdbc =
        JdbcClient.create(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    jdbc.sql(
            "create table sale (id uuid primary key, completed_at timestamptz not null,"
                + " receipt_no text not null, grand_total numeric(19,4) not null)")
        .update();
  }

  /** 11 sales with ties on time and total, so the tie-breaker matters. */
  @BeforeEach
  void fill() {
    jdbc.sql("delete from sale").update();
    String[][] rows = {
      {"01", "2026-11-19T04:00:00Z", "R-07", "100.0000"},
      {"02", "2026-11-19T04:00:00Z", "R-03", "250.5000"},
      {"03", "2026-11-19T04:00:00Z", "R-11", "100.0000"},
      {"04", "2026-11-19T03:59:59.999999Z", "R-01", "75.2500"},
      {"05", "2026-11-19T05:30:00Z", "R-05", "250.5000"},
      {"06", "2026-11-18T23:00:00Z", "R-09", "0.0000"},
      {"07", "2026-11-19T05:30:00Z", "R-02", "100.0000"},
      {"08", "2026-11-20T00:00:00Z", "R-04", "999.9900"},
      {"09", "2026-11-19T04:00:00Z", "R-10", "75.2500"},
      {"10", "2026-11-17T12:00:00Z", "R-08", "-20.0000"},
      {"11", "2026-11-19T05:30:00Z", "R-06", "0.0000"}
    };
    for (String[] row : rows) {
      insert(id(row[0]), Instant.parse(row[1]), row[2], row[3]);
    }
  }

  static UUID id(String n) {
    return UUID.fromString("0193f6c2-0000-7000-8000-0000000000" + n);
  }

  static void insert(UUID id, Instant at, String receipt, String total) {
    jdbc.sql("insert into sale values (:id, :at, :receipt, :total)")
        .param("id", id)
        .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
        .param("receipt", receipt)
        .param("total", new BigDecimal(total))
        .update();
  }

  static List<Sale> read(PageQuery<Sale> q) {
    return jdbc.sql(
            "select s.id, s.completed_at, s.receipt_no, s.grand_total from sale s where "
                + q.afterCondition()
                + " order by "
                + q.orderBy()
                + " limit :limit")
        .params(q.afterParams())
        .param("limit", q.fetchSize())
        .query((rs, n) ->
            new Sale(
                rs.getObject("id", UUID.class),
                rs.getObject("completed_at", OffsetDateTime.class).toInstant(),
                rs.getString("receipt_no"),
                rs.getBigDecimal("grand_total")))
        .list();
  }

  /** Every page, following nextCursor until the last. */
  static List<List<Sale>> allPages(String sort, int limit) {
    List<List<Sale>> pages = new ArrayList<>();
    String cursor = null;
    do {
      PageQuery<Sale> q = SORTING.query(new PageParams(limit, cursor, sort));
      Page<Sale> page = q.page(read(q));
      pages.add(page.items());
      cursor = page.nextCursor();
    } while (cursor != null);
    return pages;
  }

  static List<UUID> ids(List<Sale> sales) {
    return sales.stream().map(Sale::id).toList();
  }

  @ParameterizedTest(name = "sort={0}")
  @ValueSource(
      strings = {"-completedAt", "completedAt", "receiptNo", "-total", "total,-completedAt"})
  void pagesGiveEveryRowOnceInTheOrderOfOneQuery(String sort) {
    List<Sale> everything = read(SORTING.query(new PageParams(PageParams.MAX_LIMIT, null, sort)));
    assertThat(everything).hasSize(11);

    for (int limit = 1; limit <= 4; limit++) {
      List<List<Sale>> pages = allPages(sort, limit);
      List<Sale> joined = pages.stream().flatMap(List::stream).toList();

      assertThat(ids(joined)).as("limit %d", limit).isEqualTo(ids(everything));
      assertThat(pages.getLast()).as("limit %d: the last page is not empty", limit).isNotEmpty();
    }
  }

  @Test
  void aRowAddedBetweenPagesDoesNotShiftTheNextPage() {
    PageQuery<Sale> first = SORTING.query(new PageParams(3, null, null));
    Page<Sale> page1 = first.page(read(first));

    // A new sale arrives at the top of the list while the user reads page 1.
    insert(id("99"), Instant.parse("2026-11-21T00:00:00Z"), "R-12", "10.0000");

    PageQuery<Sale> second = SORTING.query(new PageParams(3, page1.nextCursor(), null));
    List<Sale> page2 = second.page(read(second)).items();

    List<Sale> everythingBefore =
        read(SORTING.query(new PageParams(PageParams.MAX_LIMIT, null, null))).stream()
            .filter(sale -> !sale.id().equals(id("99")))
            .toList();
    assertThat(ids(page2)).isEqualTo(ids(everythingBefore.subList(3, 6)));
  }

  @Test
  void theSqlTextHoldsNoValueFromTheRequest() {
    PageQuery<Sale> first = SORTING.query(new PageParams(2, null, "receiptNo"));
    String cursor = first.page(read(first)).nextCursor();

    PageQuery<Sale> next = SORTING.query(new PageParams(2, cursor, "receiptNo"));

    assertThat(next.afterCondition()).doesNotContain("R-0").contains(":after0", ":after1");
  }
}
