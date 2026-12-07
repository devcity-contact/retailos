package com.devcity.retailos.platform.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CORE-06: sorting from an allowlist, keyset SQL and cursors that can't be bent. */
class SortingTest {

  record Row(UUID id, Instant completedAt, String receiptNo, BigDecimal total) {}

  static final Sorting<Row> SORTING =
      Sorting.of(Row.class)
          .field("completedAt", "s.completed_at", Instant.class, Row::completedAt)
          .field("receiptNo", "s.receipt_no", String.class, Row::receiptNo)
          .field("total", "s.grand_total", BigDecimal.class, Row::total)
          .tieBreaker("id", "s.id", UUID.class, Row::id)
          .defaultSort("-completedAt");

  static final List<Row> ROWS =
      List.of(
          row(1, "2026-11-19T04:00:00Z", "CMB01-R02-000001", "100.5"),
          row(2, "2026-11-19T04:00:00Z", "CMB01-R02-000002", "20"),
          row(3, "2026-11-19T03:00:00Z", "CMB01-R02-000003", "300.25"));

  static Row row(int n, String at, String receipt, String total) {
    return new Row(
        UUID.fromString("0193f6c2-0000-7000-8000-00000000000" + n),
        Instant.parse(at),
        receipt,
        new BigDecimal(total));
  }

  static PageQuery<Row> query(Integer limit, String cursor, String sort) {
    return SORTING.query(new PageParams(limit, cursor, sort));
  }

  static void assertRefused(Runnable call, String field) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            InvalidRequestException.class,
            e ->
                assertThat(e.fields())
                    .containsExactly(InvalidField.of(field, InvalidField.INVALID)));
  }

  @Test
  void theFirstPageUsesTheDefaultSortAndTheDefaultLimit() {
    PageQuery<Row> q = query(null, null, null);

    assertThat(q.limit()).isEqualTo(50);
    assertThat(q.fetchSize()).isEqualTo(51);
    assertThat(q.sort()).isEqualTo("-completedAt,-id");
    assertThat(q.orderBy()).isEqualTo("s.completed_at DESC, s.id DESC");
    assertThat(q.isFirstPage()).isTrue();
    assertThat(q.afterCondition()).isEqualTo("TRUE");
    assertThat(q.afterParams()).isEmpty();
  }

  @Test
  void theTieBreakerFollowsTheLastField() {
    assertThat(query(null, null, "receiptNo").orderBy()).isEqualTo("s.receipt_no ASC, s.id ASC");
    assertThat(query(null, null, "receiptNo,-total").orderBy())
        .isEqualTo("s.receipt_no ASC, s.grand_total DESC, s.id DESC");
  }

  @ParameterizedTest(name = "sort={0}")
  @ValueSource(
      strings = {
        "price",
        "-",
        "--total",
        " , ",
        "receiptNo,receiptNo",
        "id",
        "completedAt,receiptNo,total,-completedAt",
        "completedAt; drop table sale",
        "s.completed_at"
      })
  void aSortTheListDoesNotOfferIsRefused(String sort) {
    assertRefused(() -> query(null, null, sort), "sort");
  }

  @Test
  void aBlankSortIsTheDefault() {
    assertThat(query(null, null, " ").sort()).isEqualTo("-completedAt,-id");
  }

  @Test
  void aShortPageIsTheLast() {
    Page<Row> page = query(3, null, null).page(ROWS);

    assertThat(page.items()).isEqualTo(ROWS);
    assertThat(page.isLast()).isTrue();
  }

  @Test
  void aFullPageEndsWithACursorAfterItsLastItem() {
    Page<Row> page = query(2, null, null).page(ROWS);

    assertThat(page.items()).containsExactly(ROWS.get(0), ROWS.get(1));
    assertThat(page.nextCursor()).isNotNull().doesNotContain("=", "+", "/");

    PageQuery<Row> next = query(2, page.nextCursor(), null);
    assertThat(next.isFirstPage()).isFalse();
    assertThat(next.afterValues()).containsExactly(ROWS.get(1).completedAt(), ROWS.get(1).id());
    assertThat(next.afterCondition())
        .isEqualTo("(s.completed_at < :after0 OR (s.completed_at = :after0 AND s.id < :after1))");
    assertThat(next.afterParams())
        .containsEntry(
            "after0", OffsetDateTime.ofInstant(ROWS.get(1).completedAt(), ZoneOffset.UTC))
        .containsEntry("after1", ROWS.get(1).id());
  }

  @Test
  void theConditionHandlesMixedDirections() {
    Page<Row> page = query(1, null, "receiptNo,-total").page(ROWS);

    PageQuery<Row> next = query(1, page.nextCursor(), "receiptNo,-total");
    assertThat(next.afterCondition())
        .isEqualTo(
            "(s.receipt_no > :after0"
                + " OR (s.receipt_no = :after0 AND s.grand_total < :after1)"
                + " OR (s.receipt_no = :after0 AND s.grand_total = :after1 AND s.id < :after2))");
    assertThat(next.afterValues())
        .containsExactly("CMB01-R02-000001", new BigDecimal("100.5"), ROWS.get(0).id());
  }

  @Test
  void aCursorOnlyWorksWithTheSortItWasMadeFor() {
    String cursor = query(1, null, "receiptNo").page(ROWS).nextCursor();

    assertRefused(() -> query(1, cursor, "-receiptNo"), "cursor");
    assertRefused(() -> query(1, cursor, null), "cursor");
  }

  @ParameterizedTest(name = "cursor={0}")
  @ValueSource(
      strings = {
        "not a cursor",
        "e30",
        "eyJzIjoiLWNvbXBsZXRlZEF0LC1pZCIsImEiOlsieCIsInkiXX0",
        "eyJzIjoiLWNvbXBsZXRlZEF0LC1pZCIsImEiOlsiMjAyNi0xMS0xOVQwNDowMDowMFoiXX0"
      })
  void aCursorTheServerDidNotMakeIsRefused(String cursor) {
    // {} ; {"s":"-completedAt,-id","a":["x","y"]} ; one value instead of two
    assertRefused(() -> query(1, cursor, null), "cursor");
  }

  @Test
  void anOverlongCursorIsRefusedBeforeDecoding() {
    assertRefused(() -> query(1, "a".repeat(Cursor.MAX_LENGTH + 1), null), "cursor");
  }

  @Test
  void theAllowlistRefusesColumnsThatAreNotPlainNames() {
    assertThatThrownBy(() ->
            Sorting.of(Row.class).field("total", "grand_total; drop", BigDecimal.class, Row::total))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> Sorting.of(Row.class).field("total", "s.total", Date.class, row -> new Date()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            Sorting.of(Row.class)
                .field("total", "s.total", BigDecimal.class, Row::total)
                .tieBreaker("id", "s.id", UUID.class, Row::id)
                .defaultSort("-price"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aNullSortValueIsABug() {
    Row broken = new Row(UUID.randomUUID(), null, "R", BigDecimal.ONE);

    assertThatThrownBy(() -> query(1, null, null).page(List.of(broken, broken)))
        .isInstanceOf(IllegalStateException.class);
  }
}
