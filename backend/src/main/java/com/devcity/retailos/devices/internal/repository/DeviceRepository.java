package com.devcity.retailos.devices.internal.repository;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The shop's registers' devices (DEVC-03, dd:device): a register has at most one that isn't
 * retired. Each query names the shop the transaction is set to as well as relying on row-level
 * security (TNT-02), so it stays right for a login that bypasses RLS.
 */
@Repository
public class DeviceRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public DeviceRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Retires the register's device, active or locked, to make room for its replacement (PUSH-09).
   *
   * @return how many
   */
  public int retireCurrent(UUID registerId) {
    return jdbc.sql(
            """
            update device set status = 'RETIRED', version = version + 1, updated_at = now()
             where tenant_id = %s and register_id = :register and status <> 'RETIRED'
            """
                .formatted(CURRENT_SHOP))
        .param("register", registerId)
        .update();
  }

  /** A new, active device of one of the current shop's registers; its id. */
  public UUID add(UUID registerId, String platform, String appVersion, String publicKey) {
    return jdbc.sql(
            """
            insert into device (tenant_id, register_id, platform, app_version, public_key)
            values (%s, :register, :platform, :version, :key)
            returning id
            """
                .formatted(CURRENT_SHOP))
        .param("register", registerId)
        .param("platform", platform)
        .param("version", appVersion)
        .param("key", publicKey)
        .query(UUID.class)
        .single();
  }

  /** The device's status, if it is the current shop's. */
  public java.util.Optional<String> status(UUID deviceId) {
    return jdbc.sql(
            "select status from device where tenant_id = %s and id = :id".formatted(CURRENT_SHOP))
        .param("id", deviceId)
        .query(String.class)
        .optional();
  }
}
