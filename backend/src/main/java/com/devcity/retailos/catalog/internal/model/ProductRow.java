package com.devcity.retailos.catalog.internal.model;

import java.util.UUID;

/** One product in a list or search result (A-20); its SKUs are read after, for the page. */
public record ProductRow(
    UUID id,
    String name,
    String nameSi,
    String nameTa,
    UUID categoryId,
    UUID brandId,
    UUID taxRateId,
    boolean batchTracked,
    boolean archived,
    long version) {}
