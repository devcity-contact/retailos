package com.devcity.retailos.tenancy.internal.model;

import java.util.UUID;

/**
 * The shop's business details (BIZ-02, dd:tenant).
 *
 * @param name the legal business name, printed on tax documents
 * @param vatNumber its VAT registration number, e.g. {@code 114128890-7000}; {@code null} when it
 *     isn't registered for VAT
 * @param timeZone where business dates are worked out (INV-15); not changed here
 * @param status TRIAL, ACTIVE, GRACE, LOCKED or SUSPENDED (TNT-04); not changed here
 * @param plan LITE, STARTER, BUSINESS or ENTERPRISE; not changed here
 * @param version the row's version, the ETag a change sends back as If-Match
 */
public record BusinessProfile(
    UUID id,
    String name,
    String address,
    String phone,
    String vatNumber,
    String timeZone,
    String status,
    String plan,
    long version) {}
