package com.devcity.retailos.catalog.internal.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.catalog.internal.model.ProductFilter;
import com.devcity.retailos.catalog.internal.model.ProductRow;
import com.devcity.retailos.catalog.internal.service.ProductService;
import com.devcity.retailos.platform.paging.Page;
import com.devcity.retailos.platform.paging.PageParams;
import com.devcity.retailos.platform.paging.PageQuery;
import com.devcity.retailos.testdata.TestShop;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * CATL-10: finding products in a shop with 50,000 of them (A-20), beside 200,000 of other shops.
 * Every kind of search gives the right products, as the application's role with row-level security
 * on (INV-01); reads only the shop's own rows, through an index that starts with the shop, never
 * the whole table; and answers well within a person's patience. The shops are made once for the
 * class and removed afterwards.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProductSearchAtScaleIT extends IntegrationTest {

  static final Logger log = LoggerFactory.getLogger(ProductSearchAtScaleIT.class);

  static final int PRODUCTS = 50_000;

  /**
   * The slowest a search may be, as the median of five runs. The plans are what keep it fast; this
   * catches a plan that is right on paper and slow anyway, with room for a busy CI runner.
   */
  static final Duration BUDGET = Duration.ofMillis(300);

  static final String[] WORDS = {
    "Panadol",
    "Amoxil",
    "Samaposha",
    "Anchor",
    "Munchee",
    "Sunlight",
    "Lifebuoy",
    "Signal",
    "Elephant",
    "Maliban",
    "Kotmale",
    "Nestomalt",
    "Lakspray",
    "Keells",
    "Prima",
    "Harischandra",
    "Siddhalepa",
    "Link",
    "Baby Cheramy",
    "Clogard",
    "Velvet",
    "Rani",
    "Astra",
    "Highland",
    "Ritzbury"
  };

  static final String[] FORMS = {"Tablet", "Syrup", "Pack", "Bottle", "Sachet", "Tin", "Bar"};

  @Autowired ProductSearchRepository search;

  TestShop shop;
  List<TestShop> others = new ArrayList<>();
  List<UUID> categories;
  UUID brand;

  @BeforeAll
  void fiftyThousandProducts() {
    shop = TestShop.create(jdbc, "Big Super", "CMB01");
    categories = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      categories.add(
          jdbc.sql("insert into category (tenant_id, name) values (:t, :n) returning id")
              .param("t", shop.tenant())
              .param("n", "Category " + i)
              .query(UUID.class)
              .single());
    }
    brand =
        jdbc.sql("insert into brand (tenant_id, name) values (:t, 'House brand') returning id")
            .param("t", shop.tenant())
            .query(UUID.class)
            .single();
    seed(shop, PRODUCTS, "479");
    // Other shops with the same names and codes: they must never show up (INV-01), and a search
    // must not read their rows.
    for (int i = 0; i < 8; i++) {
      TestShop other = TestShop.create(jdbc, "Other shop " + i, "KDY01");
      others.add(other);
      seed(other, 25_000, "479");
    }
    jdbc.sql("analyze product").update();
    jdbc.sql("analyze sku").update();
    jdbc.sql("analyze barcode").update();
  }

  /**
   * Products 1 to {@code count}: product i is named after a word and a form with its number, as
   * {@link #nameOf}, with a Sinhala and a Tamil name on every fifth; its SKU is {@code SKU-001234}
   * and its barcode {@code 4790000001234}. Every 100th is archived; every 10th has the brand.
   */
  void seed(TestShop into, int count, String prefix) {
    UUID[] cats = into == shop ? categories.toArray(UUID[]::new) : new UUID[] {into.category()};
    jdbc.sql(
            """
            insert into product (tenant_id, category_id, brand_id, name, name_si, name_ta,
                                 tax_rate_id, archived_at)
            select :t,
                   (cast(:cats as uuid[]))[1 + i % cardinality(cast(:cats as uuid[]))],
                   case when i % 10 = 0 then cast(:brand as uuid) end,
                   (cast(:words as text[]))[1 + i % cardinality(cast(:words as text[]))]
                       || ' ' || (cast(:forms as text[]))[1 + i % cardinality(cast(:forms as text[]))]
                       || ' ' || lpad(i::text, 5, '0'),
                   case when i % 5 = 0 then 'පැනඩෝල් ' || lpad(i::text, 5, '0') end,
                   case when i % 5 = 0 then 'பனடோல் ' || lpad(i::text, 5, '0') end,
                   :tax,
                   case when i % 100 = 0 then now() end
            from generate_series(1, :count) i
            """)
        .param("t", into.tenant())
        .param("cats", cats)
        .param("brand", into == shop ? brand : null)
        .param("words", WORDS)
        .param("forms", FORMS)
        .param("tax", into.taxRate())
        .param("count", count)
        .update();
    jdbc.sql(
            """
            insert into sku (tenant_id, product_id, sku_code, base_unit_id)
            select p.tenant_id, p.id, 'SKU-' || lpad(right(p.name, 5), 6, '0'), :unit
            from product p where p.tenant_id = :t
            """)
        .param("t", into.tenant())
        .param("unit", into.unit())
        .update();
    jdbc.sql(
            """
            insert into barcode (tenant_id, sku_id, code, type)
            select s.tenant_id, s.id, :prefix || lpad(right(s.sku_code, 6), 10, '0'), 'EAN13'
            from sku s where s.tenant_id = :t
            """)
        .param("t", into.tenant())
        .param("prefix", prefix)
        .update();
  }

  /** Product i's name, as {@link #seed} makes it. */
  static String nameOf(int i) {
    return WORDS[i % WORDS.length] + " " + FORMS[i % FORMS.length] + " " + "%05d".formatted(i);
  }

  @AfterAll
  void removeThem() {
    List<TestShop> all = new ArrayList<>(others);
    all.add(shop);
    String shops = String.join(",", all.stream().map(gone -> "'" + gone.tenant() + "'").toList());
    // One block on one connection, without the foreign key checks: nothing else points at these
    // rows, and checking each of 250,000 SKUs against every table that may point at one takes
    // minutes. The ids are the test's own UUIDs.
    jdbc.sql(
            """
            do $$
            begin
              set local session_replication_role = replica;
              delete from barcode where tenant_id in (%s);
              delete from sku where tenant_id in (%s);
              delete from product where tenant_id in (%s);
            end
            $$
            """
                .formatted(shops, shops, shops))
        .update();
  }

  static PageQuery<ProductRow> firstPage() {
    return ProductService.SORTING.query(new PageParams(null, null, null));
  }

  static ProductFilter text(String text) {
    return new ProductFilter(text, null, null, false);
  }

  List<String> names(ProductFilter filter) {
    return names(filter, firstPage());
  }

  List<String> names(ProductFilter filter, PageQuery<ProductRow> page) {
    return page.page(asApp(shop.tenant(), jdbc -> search.page(filter, page))).items().stream()
        .map(ProductRow::name)
        .toList();
  }

  /** The plan of the search as the application runs it, with the shop's row-level security. */
  String plan(ProductFilter filter) {
    ProductSearchRepository.Statement statement = search.statement(filter, firstPage());
    List<String> lines =
        asApp(
            shop.tenant(),
            jdbc ->
                jdbc.sql("explain " + statement.sql())
                    .params(statement.params())
                    .query(String.class)
                    .list());
    return String.join("\n", lines);
  }

  /** The median of five runs, after one to warm up. */
  Duration timed(String what, Supplier<?> work) {
    work.get();
    List<Duration> runs = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      long start = System.nanoTime();
      work.get();
      runs.add(Duration.ofNanos(System.nanoTime() - start));
    }
    Collections.sort(runs);
    Duration median = runs.get(2);
    log.info("CATL-10 search at {} products, {}: {} ms", PRODUCTS, what, median.toMillis());
    return median;
  }

  void fast(String what, ProductFilter filter) {
    assertThat(timed(what, () -> names(filter))).as(what).isLessThan(BUDGET);
  }

  @Test
  void partOfANameFindsItInAnyCaseAndOnlyInTheShop() {
    List<String> found = names(text("panadol tablet 0"));

    assertThat(found).isNotEmpty().allMatch(name -> name.startsWith("Panadol Tablet 0"));
    assertThat(found).isSorted();
    assertThat(names(text(nameOf(1234).toLowerCase()))).containsExactly(nameOf(1234));
    fast("part of a name", text("panadol tablet 0"));
    fast("a rare part of a name", text(nameOf(1234).toLowerCase()));
  }

  @Test
  void aSinhalaOrTamilNameIsFoundToo() {
    assertThat(names(text("පැනඩෝල් 01235"))).containsExactly(nameOf(1235));
    assertThat(names(text("பனடோல் 01235"))).containsExactly(nameOf(1235));
    fast("a Sinhala name", text("පැනඩෝල් 01235"));
    fast("a Tamil name", text("பனடோல் 01235"));
  }

  @Test
  void partOfAnSkuCodeOrAWholeBarcodeFindsItsProduct() {
    assertThat(names(text("sku-004999"))).containsExactly(nameOf(4999));
    assertThat(names(text("4790000049999"))).containsExactly(nameOf(49999));
    fast("part of an SKU code", text("sku-004999"));
    fast("a whole barcode", text("4790000049999"));
  }

  @Test
  void theListPagesInNameOrderAndFilters() {
    PageQuery<ProductRow> first = firstPage();
    List<ProductRow> rows = asApp(shop.tenant(), jdbc -> search.page(text(null), first));
    Page<ProductRow> page = first.page(rows);
    PageQuery<ProductRow> second =
        ProductService.SORTING.query(new PageParams(null, page.nextCursor(), null));
    List<String> next = names(text(null), second);

    assertThat(page.items()).hasSize(PageParams.DEFAULT_LIMIT);
    assertThat(page.nextCursor()).isNotNull();
    assertThat(next).hasSize(PageParams.DEFAULT_LIMIT).isSorted();
    assertThat(next.getFirst()).isGreaterThan(page.items().getLast().name());
    assertThat(names(new ProductFilter(null, categories.get(3), null, false))).hasSize(50);
    assertThat(names(new ProductFilter(null, null, brand, false))).hasSize(50);
    assertThat(names(new ProductFilter(null, null, null, true)))
        .hasSize(50)
        .allMatch(name -> name.endsWith("00"));
    fast("the first page", text(null));
    assertThat(timed("the second page", () -> names(text(null), second))).isLessThan(BUDGET);
    fast("a category", new ProductFilter(null, categories.get(3), null, false));
    fast("a brand", new ProductFilter(null, null, brand, false));
    fast("archived", new ProductFilter(null, null, null, true));
  }

  @Test
  void aSearchReadsOnlyTheShopsRowsThroughItsIndexes() {
    String byName = plan(text(nameOf(1234).toLowerCase()));
    String byCode = plan(text("sku-004999"));
    String byBarcode = plan(text("4790000049999"));
    String list = plan(text(null));

    // No Seq Scan: that would read every shop's products. An index scan led by tenant_id reads only
    // this shop's.
    assertThat(byName).doesNotContain("Seq Scan on product").doesNotContain("Seq Scan on sku");
    assertThat(byCode).doesNotContain("Seq Scan on product").doesNotContain("Seq Scan on sku");
    assertThat(byBarcode).contains("barcode_tenant_id_code_key").doesNotContain("Seq Scan");
    assertThat(list).contains("product_by_name").doesNotContain("Seq Scan on product");
  }
}
