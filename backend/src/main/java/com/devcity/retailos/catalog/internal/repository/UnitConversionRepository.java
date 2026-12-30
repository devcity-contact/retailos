package com.devcity.retailos.catalog.internal.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * An SKU's pack units (dd:unit_conversion, CATL-02): how many of its base unit one pack holds, such
 * as 1 box = 10 strips. They are part of the SKU, so changing them raises the SKU's version, which
 * the client sends back as If-Match (CORE-07). Row-level security keeps each shop to its own rows
 * (INV-01); inserts take the shop from the transaction.
 */
@Repository
public class UnitConversionRepository {

  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public UnitConversionRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** What a SKU's conversions are checked against. */
  public record SkuUnit(UUID skuId, UUID baseUnitId, int baseDecimals, long version) {}

  /** One pack: {@code factor} base units in one {@code unitId}. */
  public record Conversion(UUID unitId, BigDecimal factor) {}

  public Optional<SkuUnit> sku(UUID skuId) {
    return jdbc.sql(
            """
            select s.id as sku_id, s.base_unit_id, u.decimals as base_decimals, s.version
              from sku s join unit u on u.tenant_id = s.tenant_id and u.id = s.base_unit_id
             where s.id = :id and s.archived_at is null
            """)
        .param("id", skuId)
        .query(SkuUnit.class)
        .optional();
  }

  /** The SKU's packs, by unit name. */
  public List<Conversion> conversions(UUID skuId) {
    return jdbc.sql(
            """
            select c.unit_id, c.factor
              from unit_conversion c join unit u on u.tenant_id = c.tenant_id and u.id = c.unit_id
             where c.sku_id = :sku
             order by u.name
            """)
        .param("sku", skuId)
        .query(Conversion.class)
        .list();
  }

  /**
   * Raises the SKU's version if it is still {@code expected}.
   *
   * @return false when someone else changed it first
   */
  public boolean touchSku(UUID skuId, long expected, UUID by) {
    return jdbc.sql(
                """
                update sku set version = version + 1, updated_at = now(), updated_by = :by
                 where id = :id and version = :version
                """)
            .param("id", skuId)
            .param("version", expected)
            .param("by", by)
            .update()
        == 1;
  }

  /** Replaces the SKU's packs with these. */
  public void replace(UUID skuId, List<Conversion> conversions, UUID by) {
    jdbc.sql("delete from unit_conversion where sku_id = :sku").param("sku", skuId).update();
    for (Conversion conversion : conversions) {
      jdbc.sql(
              ("insert into unit_conversion (tenant_id, sku_id, unit_id, factor, created_by)"
                      + " values (%s, :sku, :unit, :factor, :by)")
                  .formatted(CURRENT_SHOP))
          .param("sku", skuId)
          .param("unit", conversion.unitId())
          .param("factor", conversion.factor())
          .param("by", by)
          .update();
    }
  }
}
