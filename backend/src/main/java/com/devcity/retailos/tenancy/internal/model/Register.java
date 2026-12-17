package com.devcity.retailos.tenancy.internal.model;

import java.util.UUID;

/**
 * One till at a branch (DEVC-01, dd:register). Receipt numbers count per register.
 *
 * @param code part of every receipt number with the branch's: it never changes (INV-06)
 * @param active until it is deactivated (archived)
 * @param version the row's version, the ETag a change sends back as If-Match
 */
public record Register(
    UUID id, UUID branchId, String code, String name, boolean active, long version) {}
