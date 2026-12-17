package com.devcity.retailos.devices.internal.model;

import java.time.Instant;

/**
 * A kept heartbeat (DEVC-07), as the device list shows it (DEVC-08).
 *
 * @param at when the server received it
 * @param clockSkewMs the register's clock minus the server's; null if it didn't say
 */
public record HeartbeatRow(
    Instant at,
    String appVersion,
    int queueDepth,
    Integer blockedItems,
    String printerStatus,
    Long freeDiskMb,
    Instant lastPullAt,
    Instant lastPushAt,
    Long clockSkewMs) {}
