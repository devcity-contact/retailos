package com.devcity.retailos.iam.internal.model;

import java.util.List;
import java.util.UUID;

/**
 * Who has just signed in (AUTN-07): what the access token carries and what the apps show.
 *
 * @param userId the person
 * @param tenantId their shop
 * @param fullName their name
 * @param email their e-mail address
 * @param roleIds the ids of their roles that aren't archived
 * @param tokenVersion {@code app_user.token_version}, the token's {@code ver} (AUTN-12)
 * @param branches the branches they work in: all of the shop's, for a role given for every branch
 */
public record SignedInProfile(
    UUID userId,
    UUID tenantId,
    String fullName,
    String email,
    List<UUID> roleIds,
    int tokenVersion,
    List<Branch> branches) {

  public SignedInProfile {
    roleIds = List.copyOf(roleIds);
    branches = List.copyOf(branches);
  }

  /** A branch of the shop: its id, its code on receipts, its name. */
  public record Branch(UUID id, String code, String name) {}
}
