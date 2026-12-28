package com.devcity.retailos.iam.internal.model;

import java.time.Instant;
import java.util.UUID;

/**
 * One of a person's sign-ins still in use (ADMA-11): a refresh-token family (dd:refresh_token).
 *
 * @param id the family, as the access token's {@code sid}
 * @param userAgent the browser that signed in, as it said; null when it didn't say
 * @param startedAt when the person signed in
 * @param lastUsedAt its last refresh: the app refreshes while it is open
 */
public record SignInSession(UUID id, String userAgent, Instant startedAt, Instant lastUsedAt) {}
