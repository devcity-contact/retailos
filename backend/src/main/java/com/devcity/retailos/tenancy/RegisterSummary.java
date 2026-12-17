package com.devcity.retailos.tenancy;

import java.util.UUID;

/**
 * One of the shop's active registers, as a device enrolling on it needs it (DEVC-03): its code and
 * its branch's, the two parts of its receipt numbers ({branch}-{register}-{seq}, INV-06).
 *
 * @param name what the shop calls it, e.g. "Front till"; null if unnamed (DEVC-08 shows it)
 * @param lastReceiptSeq the last receipt number the server has seen from it: a device continues
 *     from the next
 */
public record RegisterSummary(
    UUID id, String code, String name, UUID branchId, String branchCode, long lastReceiptSeq) {}
