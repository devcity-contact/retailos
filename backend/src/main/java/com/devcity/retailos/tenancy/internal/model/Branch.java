package com.devcity.retailos.tenancy.internal.model;

import java.util.UUID;

/**
 * A shop's location (DEVC-01, dd:branch).
 *
 * @param code part of every receipt number: it never changes (INV-06)
 * @param timeZone the shop's, where business dates are worked out (INV-15)
 * @param version the row's version, the ETag a change sends back as If-Match
 */
public record Branch(
    UUID id,
    String code,
    String name,
    String address,
    String phone,
    String timeZone,
    long version) {}
