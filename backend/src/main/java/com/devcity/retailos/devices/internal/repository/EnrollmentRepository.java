package com.devcity.retailos.devices.internal.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * One-time enrollment codes (DEVC-02, dd:device_enrollment): only their hash is kept. Each query
 * names the shop the transaction is set to as well as relying on row-level security (TNT-02), so it
 * stays right for a login that bypasses RLS.
 */
@Repository
public class EnrollmentRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public EnrollmentRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Ends the register's codes that are still unused and unexpired, so only the newest one works.
   *
   * @return how many
   */
  public int expireUnused(UUID registerId, Instant now) {
    return jdbc.sql(
            """
            update device_enrollment set expires_at = :now
             where tenant_id = %s and register_id = :register
               and used_at is null and expires_at > :now
            """
                .formatted(CURRENT_SHOP))
        .param("now", utc(now))
        .param("register", registerId)
        .update();
  }

  /** A new code for one of the current shop's registers. */
  public void add(UUID registerId, String codeHash, Instant expiresAt, UUID by) {
    jdbc.sql(
            """
            insert into device_enrollment (tenant_id, register_id, code_hash, expires_at, created_by)
            values (%s, :register, :hash, :expires, :by)
            """
                .formatted(CURRENT_SHOP))
        .param("register", registerId)
        .param("hash", codeHash)
        .param("expires", utc(expiresAt))
        .param("by", by)
        .update();
  }

  /** How many of the register's codes still work at that time. */
  public int working(UUID registerId, Instant now) {
    return jdbc.sql(
            """
            select count(*) from device_enrollment
             where tenant_id = %s and register_id = :register
               and used_at is null and expires_at > :now
            """
                .formatted(CURRENT_SHOP))
        .param("register", registerId)
        .param("now", utc(now))
        .query(Integer.class)
        .single();
  }

  /** An unused, unexpired code found by its hash, before its shop is known. */
  public record Found(UUID id, UUID tenantId, UUID registerId) {}

  /**
   * The code with this hash, in any shop, if it is unused and unexpired: read through {@code
   * enrollment_by_code} (V16), the one query here that sees past the current shop.
   */
  public Optional<Found> byCode(String codeHash) {
    return jdbc.sql("select id, tenant_id, register_id from enrollment_by_code(:hash)")
        .param("hash", codeHash)
        .query(Found.class)
        .optional();
  }

  /**
   * Uses the code up, if it is the current shop's and still unused and unexpired: once, however
   * many try at the same time.
   *
   * @return whether this call used it
   */
  public boolean use(UUID enrollmentId, Instant now) {
    return jdbc.sql(
                """
                update device_enrollment set used_at = :now
                 where tenant_id = %s and id = :id and used_at is null and expires_at > :now
                """
                    .formatted(CURRENT_SHOP))
            .param("now", utc(now))
            .param("id", enrollmentId)
            .update()
        > 0;
  }

  private static OffsetDateTime utc(Instant at) {
    return OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
  }
}
