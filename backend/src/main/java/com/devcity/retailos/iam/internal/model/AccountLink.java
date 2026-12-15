package com.devcity.retailos.iam.internal.model;

import java.time.Instant;
import java.util.UUID;

/**
 * A one-time link's row (dd:account_link, AUTN-14), found by its token's hash.
 *
 * @param id the row
 * @param userId whose it is
 * @param expiresAt when it stops working
 * @param usedAt when it was used or replaced; {@code null} while it can be used
 */
public record AccountLink(UUID id, UUID userId, Instant expiresAt, Instant usedAt) {}
