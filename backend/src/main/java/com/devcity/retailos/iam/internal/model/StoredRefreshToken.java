package com.devcity.retailos.iam.internal.model;

import java.time.Instant;
import java.util.UUID;

/**
 * A refresh token's row (dd:refresh_token, AUTN-09), found by its hash.
 *
 * @param id the row
 * @param userId whose it is
 * @param familyId every token from one sign-in shares it
 * @param expiresAt when it stops working
 * @param revokedAt when it was used (and replaced), or revoked; {@code null} while it can be used
 */
public record StoredRefreshToken(
    UUID id, UUID userId, UUID familyId, Instant expiresAt, Instant revokedAt) {}
