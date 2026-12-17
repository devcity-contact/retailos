package com.devcity.retailos.devices.internal.model;

import java.time.Instant;

/**
 * What a register reports in its heartbeat (DEVC-07).
 *
 * @param queueDepth sales and other facts waiting to be sent
 * @param blockedItems outbox items it stopped retrying, needing support
 * @param printerStatus OK, PAPER_LOW or OFFLINE; null without a printer
 * @param freeDiskMb free disk space, in MB
 * @param lastPullAt its last successful pull
 * @param lastPushAt its last successful push
 * @param sentAt its own clock when it sent this, to measure how far that clock is off
 */
public record Heartbeat(
    int queueDepth,
    Integer blockedItems,
    String printerStatus,
    Long freeDiskMb,
    Instant lastPullAt,
    Instant lastPushAt,
    Instant sentAt) {}
