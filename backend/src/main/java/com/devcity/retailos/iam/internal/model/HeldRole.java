package com.devcity.retailos.iam.internal.model;

import java.util.UUID;

/**
 * A role someone holds, with its name, and where (dd:user_role).
 *
 * @param branchId the one branch it applies in, or {@code null} for every branch
 */
public record HeldRole(UUID userId, UUID roleId, String roleName, UUID branchId) {}
