package com.devcity.retailos.testdata;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * A completed sale of Rs 118 including Rs 18 VAT, by the shop's cashier on the register's open
 * shift, today, with the next receipt number (TEST-02). Only the sale row: a test adds the lines,
 * payments or receipt number it is about. Made with {@link TestShop#sale()}.
 */
public final class SaleBuilder {

  private final TestShop shop;
  private final UUID shift;
  private final UUID cashier;
  private final UUID priceList;
  private int receiptSeq;
  private LocalDate businessDate;

  SaleBuilder(TestShop shop) {
    this.shop = shop;
    // Made now, so create() writes only the sale (see TestShop).
    this.shift = shop.shift();
    this.cashier = shop.cashier();
    this.priceList = shop.priceList();
    this.receiptSeq = shop.next();
    this.businessDate = shop.today();
  }

  /** The receipt number on the register, e.g. 7 for CMB01-R01-000007. */
  public SaleBuilder receipt(int seq) {
    this.receiptSeq = seq;
    return this;
  }

  /** The business day the sale counts for. */
  public SaleBuilder on(LocalDate day) {
    this.businessDate = day;
    return this;
  }

  /** Writes the sale and returns its id. */
  public UUID create() {
    UUID id = UUID.randomUUID();
    shop.jdbc()
        .sql(
            "insert into sale (id, tenant_id, branch_id, register_id, cash_session_id, receipt_no,"
                + " receipt_seq, status, price_list_id, subtotal, tax_total, grand_total,"
                + " completed_at, business_date, cashier_id, register_app_ver)"
                + " values (:id, :t, :b, :r, :s, :no, :seq, 'COMPLETED', :pl, 118, 18, 118,"
                + " :at, :day, :c, '1.0.0')")
        .param("id", id)
        .param("t", shop.tenant())
        .param("b", shop.branch())
        .param("r", shop.register())
        .param("s", shift)
        .param("no", "%s-R01-%06d".formatted(shop.branchCode(), receiptSeq))
        .param("seq", receiptSeq)
        .param("pl", priceList)
        .param("at", OffsetDateTime.now(ZoneOffset.UTC))
        .param("day", businessDate)
        .param("c", cashier)
        .update();
    return id;
  }
}
