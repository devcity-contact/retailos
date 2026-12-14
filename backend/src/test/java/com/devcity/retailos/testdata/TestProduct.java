package com.devcity.retailos.testdata;

import java.util.UUID;

/**
 * A product in a test, with what a sale or a batch needs from it (TEST-02).
 *
 * @param id the product
 * @param sku its one SKU
 * @param unit the SKU's base unit
 * @param taxRate the product's tax rate
 */
public record TestProduct(UUID id, UUID sku, UUID unit, UUID taxRate) {}
