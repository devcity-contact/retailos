package com.devcity.retailos.iam.internal.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * A person's current token version (AUTN-12): {@code app_user.token_version}, which the database
 * raises when their roles or permissions change or they are turned off (V9). Names the shop the
 * transaction is set to as well as relying on row-level security (TNT-02).
 */
@Repository
public class TokenVersionRepository {

  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public TokenVersionRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The person's token version; empty if they are turned off, archived or not of this shop. */
  public Optional<Integer> current(UUID userId) {
    return jdbc.sql(
            "select token_version from app_user where tenant_id = "
                + CURRENT_SHOP
                + " and id = :user and active and archived_at is null")
        .param("user", userId)
        .query(Integer.class)
        .optional();
  }

  /** Raises the person's token version, so every access token issued so far stops working. */
  public void raise(UUID userId) {
    jdbc.sql(
            "update app_user set token_version = token_version + 1 where tenant_id = "
                + CURRENT_SHOP
                + " and id = :user")
        .param("user", userId)
        .update();
  }
}
