package com.devcity.retailos.catalog.internal.model;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * One pack of an SKU (dd:unit_conversion, CATL-02): {@code factor} of its base unit in one {@code
 * unitId}, such as 1 box = 10 strips.
 */
public record PackSize(UUID unitId, BigDecimal factor) {

  public PackSize {
    Objects.requireNonNull(unitId, "unitId");
    Objects.requireNonNull(factor, "factor");
  }
}
