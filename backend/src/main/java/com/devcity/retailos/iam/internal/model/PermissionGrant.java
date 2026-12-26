package com.devcity.retailos.iam.internal.model;

import java.util.UUID;

/**
 * A permission someone holds through one of their roles, and where (ADMA-04).
 *
 * @param permission its key, e.g. user.manage
 * @param branchId the branch it counts in; null for every branch
 */
public record PermissionGrant(String permission, UUID branchId) {}
