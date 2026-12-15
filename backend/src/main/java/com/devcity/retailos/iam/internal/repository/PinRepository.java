package com.devcity.retailos.iam.internal.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Staff PINs (app_user.pin_hash, AUTN-16) of the current shop: only their Argon2id hashes. Each
 * query names the shop the transaction is set to as well as relying on row-level security (TNT-02).
 */
@Repository
public class PinRepository {

  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private static final String PERSON =
      " where tenant_id = " + CURRENT_SHOP + " and id = :user and active and archived_at is null";

  private final JdbcClient jdbc;

  public PinRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The person's PIN hash; empty without one, or for someone turned off or not of this shop. */
  public Optional<String> pinHash(UUID userId) {
    return jdbc.sql("select pin_hash from app_user" + PERSON + " and pin_hash is not null")
        .param("user", userId)
        .query(String.class)
        .optional();
  }

  /** Stores the person's new PIN hash; false if there is no such person in this shop. */
  public boolean replacePinHash(UUID userId, String hash) {
    return jdbc.sql("update app_user set pin_hash = :hash" + PERSON)
            .param("hash", hash)
            .param("user", userId)
            .update()
        == 1;
  }
}
