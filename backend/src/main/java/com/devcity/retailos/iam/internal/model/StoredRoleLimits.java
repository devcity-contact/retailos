package com.devcity.retailos.iam.internal.model;

import com.devcity.retailos.iam.RoleLimits;
import java.util.UUID;

/**
 * One role's limits as stored (AUTZ-05, dd:role_limit), or the strictest for a role without a row.
 *
 * @param version the row's version, the ETag a change sends back as If-Match; {@code 0} before the
 *     role has a row
 */
public record StoredRoleLimits(
    UUID roleId, String roleName, boolean builtIn, RoleLimits limits, long version) {}
