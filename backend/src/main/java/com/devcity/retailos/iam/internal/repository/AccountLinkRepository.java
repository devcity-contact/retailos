package com.devcity.retailos.iam.internal.repository;

import com.devcity.retailos.iam.internal.model.AccountLink;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * One-time links e-mailed to a person (dd:account_link, AUTN-14): only their tokens' hashes. Each
 * query names the shop the transaction is set to as well as relying on row-level security (TNT-02),
 * and using a link is a conditional update, so it works once even at the same time.
 */
@Repository
public class AccountLinkRepository {

  /** What a link is for (account_link.purpose). */
  public enum Purpose {
    PASSWORD_RESET,
    INVITATION,
    /** Confirms a new shop's owner's e-mail address (BIZ-01). */
    EMAIL_VERIFICATION
  }

  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public AccountLinkRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Stores a new link's hash for the person. */
  public void add(UUID userId, Purpose purpose, String tokenHash, Instant expiresAt) {
    jdbc.sql(
            "insert into account_link (tenant_id, user_id, purpose, token_hash, expires_at)"
                + " values ("
                + CURRENT_SHOP
                + ", :user, :purpose, :hash, :expires)")
        .param("user", userId)
        .param("purpose", purpose.name())
        .param("hash", tokenHash)
        .param("expires", utc(expiresAt))
        .update();
  }

  /** The link for this purpose with this hash in the current shop; empty when there is none. */
  public Optional<AccountLink> find(String tokenHash, Purpose purpose) {
    return jdbc.sql(
            "select id, user_id, expires_at, used_at from account_link where tenant_id = "
                + CURRENT_SHOP
                + " and token_hash = :hash and purpose = :purpose")
        .param("hash", tokenHash)
        .param("purpose", purpose.name())
        .query((row, n) ->
            new AccountLink(
                row.getObject("id", UUID.class),
                row.getObject("user_id", UUID.class),
                row.getObject("expires_at", OffsetDateTime.class).toInstant(),
                row.getObject("used_at", OffsetDateTime.class) == null
                    ? null
                    : row.getObject("used_at", OffsetDateTime.class).toInstant()))
        .optional();
  }

  /** Uses the link; false if it was already used or replaced. */
  public boolean use(UUID linkId, Instant at) {
    return jdbc.sql(
                "update account_link set used_at = :at where tenant_id = "
                    + CURRENT_SHOP
                    + " and id = :id and used_at is null")
            .param("at", utc(at))
            .param("id", linkId)
            .update()
        == 1;
  }

  /** Ends the person's unused links for this purpose, when a newer one replaces them. */
  public void replaceUnused(UUID userId, Purpose purpose, Instant at) {
    jdbc.sql(
            "update account_link set used_at = :at where tenant_id = "
                + CURRENT_SHOP
                + " and user_id = :user and purpose = :purpose and used_at is null")
        .param("at", utc(at))
        .param("user", userId)
        .param("purpose", purpose.name())
        .update();
  }

  /** Whether a link for this purpose was made for the person since then. */
  public boolean madeSince(UUID userId, Purpose purpose, Instant since) {
    return jdbc.sql(
            "select exists (select from account_link where tenant_id = "
                + CURRENT_SHOP
                + " and user_id = :user and purpose = :purpose and created_at > :since)")
        .param("user", userId)
        .param("purpose", purpose.name())
        .param("since", utc(since))
        .query(Boolean.class)
        .single();
  }

  private static OffsetDateTime utc(Instant at) {
    return OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
  }
}
