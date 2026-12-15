package com.devcity.retailos.iam.internal.repository;

import com.devcity.retailos.iam.internal.model.StoredRefreshToken;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Refresh tokens (dd:refresh_token, AUTN-09) of the current shop: only their hashes are stored.
 * Each query names the shop the transaction is set to as well as relying on row-level security
 * (TNT-02), and using a token up is a conditional update, so one token can't be used twice at the
 * same time.
 */
@Repository
public class RefreshTokenRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public RefreshTokenRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Stores a new token's hash for the person, in the family. */
  public void add(UUID userId, UUID familyId, String tokenHash, Instant expiresAt) {
    jdbc.sql(
            "insert into refresh_token (tenant_id, user_id, family_id, token_hash, expires_at,"
                + " created_by) values ("
                + CURRENT_SHOP
                + ", :user, :family, :hash, :expires, :user)")
        .param("user", userId)
        .param("family", familyId)
        .param("hash", tokenHash)
        .param("expires", OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC))
        .update();
  }

  /** The token with this hash in the current shop; empty when there is none. */
  public Optional<StoredRefreshToken> find(String tokenHash) {
    return jdbc.sql(
            "select id, user_id, family_id, expires_at, revoked_at from refresh_token"
                + " where tenant_id = "
                + CURRENT_SHOP
                + " and token_hash = :hash")
        .param("hash", tokenHash)
        .query((row, n) ->
            new StoredRefreshToken(
                row.getObject("id", UUID.class),
                row.getObject("user_id", UUID.class),
                row.getObject("family_id", UUID.class),
                row.getObject("expires_at", OffsetDateTime.class).toInstant(),
                row.getObject("revoked_at", OffsetDateTime.class) == null
                    ? null
                    : row.getObject("revoked_at", OffsetDateTime.class).toInstant()))
        .optional();
  }

  /** Uses the token up; false if it was already used or revoked. */
  public boolean useUp(UUID tokenId, Instant at) {
    return jdbc.sql(
                "update refresh_token set revoked_at = :at where tenant_id = "
                    + CURRENT_SHOP
                    + " and id = :id and revoked_at is null")
            .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
            .param("id", tokenId)
            .update()
        == 1;
  }

  /** Revokes every token of the person still in use, in every family; how many. */
  public int revokeAllOf(UUID userId, Instant at) {
    return jdbc.sql(
            "update refresh_token set revoked_at = :at where tenant_id = "
                + CURRENT_SHOP
                + " and user_id = :user and revoked_at is null")
        .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
        .param("user", userId)
        .update();
  }

  /** Revokes every token of the family still in use; how many. */
  public int revokeFamily(UUID familyId, Instant at) {
    return jdbc.sql(
            "update refresh_token set revoked_at = :at where tenant_id = "
                + CURRENT_SHOP
                + " and family_id = :family and revoked_at is null")
        .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
        .param("family", familyId)
        .update();
  }
}
