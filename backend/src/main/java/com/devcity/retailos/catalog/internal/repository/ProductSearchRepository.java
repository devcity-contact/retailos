package com.devcity.retailos.catalog.internal.repository;

import com.devcity.retailos.catalog.internal.model.ProductFilter;
import com.devcity.retailos.catalog.internal.model.ProductRow;
import com.devcity.retailos.platform.paging.PageQuery;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Finding products (CATL-03, A-20): by any of their names or an SKU code, in part and in any case,
 * or by a barcode exactly; by category (a top-level one includes its subcategories) and brand; one
 * page at a time, with keyset paging (CORE-06). Row-level security keeps it to the shop (INV-01).
 * Each part has its index, for shops with 50,000 products (CATL-10, V26).
 */
@Repository
public class ProductSearchRepository {

  private static final String COLUMNS =
      "p.id, p.name, p.name_si, p.name_ta, p.category_id, p.brand_id, p.tax_rate_id,"
          + " p.batch_tracked, p.archived_at is not null as archived, p.version";

  private final JdbcClient jdbc;

  public ProductSearchRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<ProductRow> page(ProductFilter filter, PageQuery<ProductRow> page) {
    Statement statement = statement(filter, page);
    return jdbc.sql(statement.sql()).params(statement.params()).query(ProductRow.class).list();
  }

  /** A query with its named parameters; its plan is checked at 50,000 products (CATL-10). */
  record Statement(String sql, Map<String, Object> params) {}

  Statement statement(ProductFilter filter, PageQuery<ProductRow> page) {
    StringBuilder sql = new StringBuilder("select " + COLUMNS + " from product p where ");
    sql.append(filter.archived() ? "p.archived_at is not null" : "p.archived_at is null");
    Map<String, Object> params = new HashMap<>();
    if (filter.categoryId() != null) {
      sql.append(
          " and p.category_id in (select c.id from category c where c.id = :category"
              + " or c.parent_id = :category)");
      params.put("category", filter.categoryId());
    }
    if (filter.brandId() != null) {
      sql.append(" and p.brand_id = :brand");
      params.put("brand", filter.brandId());
    }
    if (filter.text() != null && !filter.text().isBlank()) {
      String text = filter.text().strip();
      // One branch per index (V26): the names' and SKU codes' trigram indexes, and the barcode's
      // unique code. An OR of EXISTS on the product itself would read every product instead.
      sql.append(
          " and p.id in (select n.id from product n where n.name ilike :like escape '\\'"
              + " or n.name_si ilike :like escape '\\' or n.name_ta ilike :like escape '\\'"
              + " union all select s.product_id from sku s where s.sku_code ilike :like escape '\\'"
              + " union all select s.product_id from barcode b join sku s on s.id = b.sku_id"
              + " where b.code = :exact)");
      params.put("like", "%" + escaped(text) + "%");
      params.put("exact", text);
    }
    sql.append(" and ")
        .append(page.afterCondition())
        .append(" order by ")
        .append(page.orderBy())
        .append(" limit :limit");
    params.putAll(page.afterParams());
    params.put("limit", page.fetchSize());
    return new Statement(sql.toString(), params);
  }

  private static String escaped(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
