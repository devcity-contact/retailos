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
 * The indexes for 50,000 products come with CATL-10.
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
      sql.append(
          " and (p.name ilike :like escape '\\' or coalesce(p.name_si, '') ilike :like escape '\\'"
              + " or coalesce(p.name_ta, '') ilike :like escape '\\'"
              + " or exists (select 1 from sku s where s.product_id = p.id"
              + " and s.sku_code ilike :like escape '\\')"
              + " or exists (select 1 from sku s join barcode b on b.sku_id = s.id"
              + " where s.product_id = p.id and b.code = :exact))");
      params.put("like", "%" + escaped(text) + "%");
      params.put("exact", text);
    }
    sql.append(" and ")
        .append(page.afterCondition())
        .append(" order by ")
        .append(page.orderBy())
        .append(" limit :limit");
    return jdbc.sql(sql.toString())
        .params(params)
        .params(page.afterParams())
        .param("limit", page.fetchSize())
        .query(ProductRow.class)
        .list();
  }

  private static String escaped(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
