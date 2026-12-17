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

  /** What checking a device's signed request needs. */
  public record Credential(UUID id, UUID registerId, String status, String publicKey) {}

  /** The device's register, status and public key, if it is the current shop's. */
  public java.util.Optional<Credential> credential(UUID deviceId) {
    return jdbc.sql(
            """
            select id, register_id, status, public_key from device
             where tenant_id = %s and id = :id
            """
                .formatted(CURRENT_SHOP))
        .param("id", deviceId)
        .query(Credential.class)
        .optional();
  }

  /**
   * Moves the current shop's device from one status to another (DEVC-06).
   *
   * @return false if it wasn't in the {@code from} status (any more)
   */
  public boolean changeStatus(UUID deviceId, String from, String to) {
    return jdbc.sql(
                """
                update device set status = :to, version = version + 1, updated_at = now()
                 where tenant_id = %s and id = :id and status = :from
                """
                    .formatted(CURRENT_SHOP))
            .param("to", to)
            .param("id", deviceId)
            .param("from", from)
            .update()
        == 1;
  }

  /**
   * Notes that the device was in touch now, with that app version if it said (DEVC-07).
   *
   * @return false if the device isn't the current shop's
   */
  public boolean seen(UUID deviceId, java.time.Instant at, String appVersion) {
    return jdbc.sql(
                """
                update device set last_seen_at = :at, app_version = coalesce(:version, app_version)
                 where tenant_id = %s and id = :id
                """
                    .formatted(CURRENT_SHOP))
            .param("at", java.time.OffsetDateTime.ofInstant(at, java.time.ZoneOffset.UTC))
            .param("version", appVersion)
            .param("id", deviceId)
            .update()
        == 1;
  }

  /** The current shop's devices that aren't retired, each with its last heartbeat (DEVC-08). */
  public java.util.List<com.devcity.retailos.devices.internal.model.DeviceRow> current() {
    return jdbc.sql(WITH_LAST_HEARTBEAT.formatted(CURRENT_SHOP) + " and d.status <> 'RETIRED'")
        .query(DeviceRepository::row)
        .list();
  }

  /** One of the current shop's devices, retired or not, with its last heartbeat (DEVC-08). */
  public java.util.Optional<com.devcity.retailos.devices.internal.model.DeviceRow> one(
      UUID deviceId) {
    return jdbc.sql(WITH_LAST_HEARTBEAT.formatted(CURRENT_SHOP) + " and d.id = :id")
        .param("id", deviceId)
        .query(DeviceRepository::row)
        .optional();
  }

  /** Devices with their last heartbeat; %s is the current shop. */
  private static final String WITH_LAST_HEARTBEAT =
      """
      select d.id, d.register_id, d.platform, d.app_version, d.status, d.last_seen_at,
             d.created_at, h.at as h_at, h.app_version as h_app_version, h.queue_depth,
             h.blocked_items, h.printer_status, h.free_disk_mb, h.last_pull_at, h.last_push_at,
             h.clock_skew_ms
        from device d
        left join lateral (
              select * from device_heartbeat x
               where x.tenant_id = d.tenant_id and x.device_id = d.id
               order by x.at desc
               limit 1) h on true
       where d.tenant_id = %s
      """;

  private static com.devcity.retailos.devices.internal.model.DeviceRow row(
      java.sql.ResultSet rs, int n) throws java.sql.SQLException {
    java.time.Instant beat = HeartbeatRepository.instant(rs, "h_at");
    return new com.devcity.retailos.devices.internal.model.DeviceRow(
        rs.getObject("id", UUID.class),
        rs.getObject("register_id", UUID.class),
        rs.getString("platform"),
        rs.getString("app_version"),
        rs.getString("status"),
        HeartbeatRepository.instant(rs, "last_seen_at"),
        HeartbeatRepository.instant(rs, "created_at"),
        beat == null ? null : HeartbeatRepository.heartbeat(rs, beat, "h_app_version"));
  }

  /** Notes that the device was in touch now. */
  public void seen(UUID deviceId, java.time.Instant at) {
    jdbc.sql(
            "update device set last_seen_at = :at where tenant_id = %s and id = :id"
                .formatted(CURRENT_SHOP))
        .param("at", java.time.OffsetDateTime.ofInstant(at, java.time.ZoneOffset.UTC))
        .param("id", deviceId)
        .update();
  }
}
