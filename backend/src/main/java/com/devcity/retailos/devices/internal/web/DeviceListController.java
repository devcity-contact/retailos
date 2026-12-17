package com.devcity.retailos.devices.internal.web;

import com.devcity.retailos.devices.internal.model.Attention;
import com.devcity.retailos.devices.internal.model.DeviceRow;
import com.devcity.retailos.devices.internal.model.DeviceSummary;
import com.devcity.retailos.devices.internal.model.HeartbeatRow;
import com.devcity.retailos.devices.internal.service.DeviceListService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PostFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * The shop's devices and how each is doing (DEVC-08, screen A-83), for someone who manages devices:
 * those of the branches where they do.
 */
@RestController
class DeviceListController {

  private final DeviceListService devices;

  DeviceListController(DeviceListService devices) {
    this.devices = devices;
  }

  @GetMapping(path = "/api/v1/devices", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'device.manage')")
  @PostFilter("hasPermission(filterObject.branchId(), 'device.manage')")
  public List<DeviceView> listDevices() {
    return devices.list().stream()
        .map(DeviceView::of)
        .collect(java.util.stream.Collectors.toList());
  }

  @GetMapping(path = "/api/v1/devices/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'device.manage')")
  public DeviceDetailView getDevice(@PathVariable UUID id) {
    DeviceListService.DeviceDetail detail = devices.one(devices.branchOf(id), id);
    return new DeviceDetailView(
        DeviceView.of(detail.device()),
        detail.recentHeartbeats().stream().map(HeartbeatView::of).toList());
  }

  /**
   * A register's device.
   *
   * @param registerCode its branch's code and its register's, e.g. CMB01-R02
   * @param registerName what the shop calls the register; null if unnamed
   * @param platform WINDOWS or ANDROID
   * @param status ACTIVE, LOCKED or RETIRED
   * @param appVersion the app version it last reported
   * @param online in touch within the last 5 minutes
   * @param lastSeenAt its last contact; null if none yet
   * @param enrolledAt when it was enrolled
   * @param lastHeartbeat null if it hasn't sent one
   * @param attention why it needs help; empty if it doesn't
   */
  record DeviceView(
      UUID id,
      UUID registerId,
      String registerCode,
      String registerName,
      UUID branchId,
      String platform,
      String status,
      String appVersion,
      boolean online,
      Instant lastSeenAt,
      Instant enrolledAt,
      HeartbeatView lastHeartbeat,
      List<Attention> attention) {

    static DeviceView of(DeviceSummary summary) {
      DeviceRow device = summary.device();
      return new DeviceView(
          device.id(),
          device.registerId(),
          summary.registerCode(),
          summary.registerName(),
          summary.branchId(),
          device.platform(),
          device.status(),
          device.appVersion(),
          summary.online(),
          device.lastSeenAt(),
          device.enrolledAt(),
          device.lastHeartbeat() == null ? null : HeartbeatView.of(device.lastHeartbeat()),
          summary.attention());
    }
  }

  /**
   * What a register reported in a heartbeat.
   *
   * @param at when the server received it
   * @param queueDepth sales and other facts waiting to be sent
   * @param blockedItems outbox items it stopped retrying
   * @param printerStatus OK, PAPER_LOW or OFFLINE; null without a printer
   * @param freeDiskMb free disk space, in MB
   * @param lastPullAt its last successful pull
   * @param lastPushAt its last successful push
   * @param clockSkewMs its clock minus the server's, in milliseconds
   */
  record HeartbeatView(
      Instant at,
      String appVersion,
      int queueDepth,
      Integer blockedItems,
      String printerStatus,
      Long freeDiskMb,
      Instant lastPullAt,
      Instant lastPushAt,
      Long clockSkewMs) {

    static HeartbeatView of(HeartbeatRow beat) {
      return new HeartbeatView(
          beat.at(),
          beat.appVersion(),
          beat.queueDepth(),
          beat.blockedItems(),
          beat.printerStatus(),
          beat.freeDiskMb(),
          beat.lastPullAt(),
          beat.lastPushAt(),
          beat.clockSkewMs());
    }
  }

  /**
   * A device with its recent heartbeats.
   *
   * @param recentHeartbeats the last 60, newest first
   */
  record DeviceDetailView(DeviceView device, List<HeartbeatView> recentHeartbeats) {}
}
