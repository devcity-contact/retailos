package com.devcity.retailos.devices.internal.model;

import java.time.Instant;
import java.util.UUID;

/**
 * A register's device with its last heartbeat (DEVC-08).
 *
 * @param lastSeenAt its last contact: a token or a heartbeat; null if none yet
 * @param enrolledAt when it was enrolled
 * @param lastHeartbeat null if it hasn't sent one
 */
public record DeviceRow(
    UUID id,
    UUID registerId,
    String platform,
    String appVersion,
    String status,
    Instant lastSeenAt,
    Instant enrolledAt,
    HeartbeatRow lastHeartbeat) {}
