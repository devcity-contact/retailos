package com.devcity.retailos.iam.internal.model;

import com.devcity.retailos.iam.Permission;
import java.util.List;
import java.util.UUID;

/**
 * A named bundle of permissions in one shop (AUTZ-02, dd:role): one of the six built-in roles,
 * which are copied and never edited, or one the shop made.
 *
 * @param permissions in the catalog's order
 * @param version the row's version, the ETag a change sends back as If-Match (CORE-07)
 */
public record Role(
    UUID id, String name, boolean builtIn, List<Permission> permissions, long version) {

  public Role {
    permissions = permissions.stream().sorted().toList();
  }
}
