package com.devcity.retailos.iam;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Optional;

/**
 * Every permission, defined once (AUTZ-01, ../Doc/security.html#rbac): the matrix's rows. Roles are
 * bundles of these; a shop's custom roles use the same ones. The database lists the same keys in
 * {@code system_permissions()} (V6), which {@code role_permission} grants refer to;
 * PermissionCatalogIT keeps the two equal, so a permission is added in both places in one change.
 * The apps get the list from {@code GET /api/v1/permissions}, and its keys as a type through the
 * OpenAPI document.
 *
 * <p>Each one's text for people is {@code permission.<key>} in the message bundles.
 */
public enum Permission {
  SALE_CREATE("sale.create", Area.SALES),
  SALE_DISCOUNT_WITHIN_LIMIT("sale.discount.within_limit", Area.SALES),
  SALE_DISCOUNT_OVERRIDE("sale.discount.override", Area.SALES),
  SALE_VOID_OPEN("sale.void_open", Area.SALES),
  REFUND_CREATE_WITHIN_LIMIT("refund.create.within_limit", Area.SALES),
  REFUND_CREATE_ABOVE_LIMIT("refund.create.above_limit", Area.SALES),
  PRICE_OVERRIDE_AT_TILL("price.override_at_till", Area.SALES),
  CASH_DRAWER_NO_SALE("cash.drawer.no_sale", Area.CASH),
  SHIFT_OPEN_CLOSE("shift.open_close", Area.CASH),
  SHIFT_REVIEW_VARIANCE("shift.review_variance", Area.CASH),
  EXCEPTION_RESOLVE("exception.resolve", Area.STOCK),
  STOCK_RECEIVE("stock.receive", Area.STOCK),
  STOCK_ADJUST("stock.adjust", Area.STOCK),
  BATCH_BLOCK("batch.block", Area.STOCK),
  CATALOG_EDIT("catalog.edit", Area.CATALOG),
  PRICE_EDIT("price.edit", Area.CATALOG),
  CUSTOMER_EDIT("customer.edit", Area.CUSTOMERS),
  CUSTOMER_CREDIT_MANAGE("customer.credit.manage", Area.CUSTOMERS),
  REPORT_VIEW("report.view", Area.REPORTS),
  REPORT_VIEW_PROFIT("report.view_profit", Area.REPORTS),
  TAX_DOCUMENTS_VIEW("tax.documents.view", Area.TAX),
  TAX_DOCUMENTS_ISSUE("tax.documents.issue", Area.TAX),
  USER_MANAGE("user.manage", Area.ADMIN),
  DEVICE_MANAGE("device.manage", Area.ADMIN),
  TENANT_SETTINGS("tenant.settings", Area.ADMIN),
  TENANT_MODULES("tenant.modules", Area.ADMIN),
  AUDIT_VIEW("audit.view", Area.ADMIN);

  /** Where a permission belongs, for grouping it in the role editor. */
  public enum Area {
    SALES,
    CASH,
    STOCK,
    CATALOG,
    CUSTOMERS,
    REPORTS,
    TAX,
    ADMIN
  }

  private final String key;
  private final Area area;

  Permission(String key, Area area) {
    this.key = key;
    this.area = area;
  }

  /**
   * The key stored in {@code role_permission} and used in {@code @PreAuthorize}, e.g. sale.create;
   * also how it is written in JSON, so the OpenAPI document lists the keys.
   */
  @JsonValue
  public String key() {
    return key;
  }

  public Area area() {
    return area;
  }

  /** The permission with this key, if there is one. */
  public static Optional<Permission> of(String key) {
    return Arrays.stream(values()).filter(p -> p.key.equals(key)).findFirst();
  }
}
