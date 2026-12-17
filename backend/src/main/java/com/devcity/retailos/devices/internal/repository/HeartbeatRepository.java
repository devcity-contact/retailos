package com.devcity.retailos.devices.internal.repository;

import com.devcity.retailos.devices.internal.model.Heartbeat;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Registers' heartbeats (DEVC-07), in the current shop. */
@Repository
public class HeartbeatRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public HeartbeatRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Keeps a heartbeat of the current shop's device, received at {@code at}.
   *
   * @return false if the device isn't the current shop's
   */
  public boolean add(
      UUID deviceId, Instant at, String appVersion, Heartbeat beat, Long clockSkewMs) {
    return jdbc.sql(
                """
                insert into device_heartbeat
                       (tenant_id, device_id, at, app_version, queue_depth, blocked_items,
                        printer_status, free_disk_mb, last_pull_at, last_push_at, clock_skew_ms)
                select tenant_id, id, :at, :version, :queue, :blocked,
                       :printer, :disk, :pulled, :pushed, :skew
                  from device
                 where tenant_id = %s and id = :device
                """
                    .formatted(CURRENT_SHOP))
            .param("at", utc(at))
            .param("version", appVersion)
            .param("queue", beat.queueDepth())
            .param("blocked", beat.blockedItems())
            .param("printer", beat.printerStatus())
            .param("disk", beat.freeDiskMb())
            .param("pulled", utc(beat.lastPullAt()))
            .param("pushed", utc(beat.lastPushAt()))
            .param("skew", clockSkewMs)
            .param("device", deviceId)
            .update()
        == 1;
  }

  /**
   * Deletes the current shop's heartbeats received before then.
   *
   * @return how many
   */
  public int deleteBefore(Instant before) {
    return jdbc.sql(
            "delete from device_heartbeat where tenant_id = %s and at < :before"
                .formatted(CURRENT_SHOP))
        .param("before", utc(before))
        .update();
  }

  /** The device's last heartbeats, newest first (DEVC-08). */
  public java.util.List<com.devcity.retailos.devices.internal.model.HeartbeatRow> recent(
      UUID deviceId, int limit) {
    return jdbc.sql(
            """
            select at, app_version, queue_depth, blocked_items, printer_status, free_disk_mb,
                   last_pull_at, last_push_at, clock_skew_ms
              from device_heartbeat
             where tenant_id = %s and device_id = :device
             order by at desc
             limit :limit
            """
                .formatted(CURRENT_SHOP))
        .param("device", deviceId)
        .param("limit", limit)
        .query((rs, n) -> heartbeat(rs, instant(rs, "at"), "app_version"))
        .list();
  }

  static com.devcity.retailos.devices.internal.model.HeartbeatRow heartbeat(
      java.sql.ResultSet rs, Instant at, String versionColumn) throws java.sql.SQLException {
    return new com.devcity.retailos.devices.internal.model.HeartbeatRow(
        at,
        rs.getString(versionColumn),
        rs.getInt("queue_depth"),
        rs.getObject("blocked_items", Integer.class),
        rs.getString("printer_status"),
        rs.getObject("free_disk_mb", Long.class),
        instant(rs, "last_pull_at"),
        instant(rs, "last_push_at"),
        rs.getObject("clock_skew_ms", Long.class));
  }

  static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
    OffsetDateTime at = rs.getObject(column, OffsetDateTime.class);
    return at == null ? null : at.toInstant();
  }

  private static OffsetDateTime utc(Instant at) {
    return at == null ? null : OffsetDateTime.ofInstant(at, ZoneOffset.UTC);
  }
}
