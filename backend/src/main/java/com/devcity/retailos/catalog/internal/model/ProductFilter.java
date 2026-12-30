package com.devcity.retailos.catalog.internal.model;

import java.util.UUID;

/**
 * What a product list is narrowed to (A-20).
 *
 * @param text matches any of the names or an SKU code, in part, or a barcode exactly
 * @param categoryId the category, or a top-level one with its subcategories
 * @param archived true for archived products only, false for active ones
 */
public record ProductFilter(String text, UUID categoryId, UUID brandId, boolean archived) {}
