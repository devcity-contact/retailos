package com.devcity.retailos.devices.internal.web;

import com.devcity.retailos.devices.internal.model.Heartbeat;
import com.devcity.retailos.devices.internal.service.HeartbeatService;
import com.devcity.retailos.platform.web.RequestContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * A register's heartbeat (DEVC-07, screen R-19), every minute or so while online, with its own
 * token. The device is the one the token is bound to ({@code X-Device-Id}, checked against it), and
 * the app version comes from {@code X-App-Version}. A register below the minimum app version still
 * sends it (AppVersionInterceptor), so support sees it.
 */
@RestController
class HeartbeatController {

  private final HeartbeatService heartbeats;

  HeartbeatController(HeartbeatService heartbeats) {
    this.heartbeats = heartbeats;
  }

  @PostMapping(
      path = "/sync/v1/heartbeat",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated() and principal.deviceOnly()")
  public ResponseEntity<HeartbeatAnswer> heartbeat(@Valid @RequestBody HeartbeatRequest request) {
    RequestContext context = RequestContext.current().orElse(null);
    UUID device = context == null ? null : context.deviceId();
    if (device == null) {
      // The token check lets a register's token in only with its X-Device-Id.
      throw new AccessDeniedException("A heartbeat comes from a register's device");
    }
    HeartbeatService.Answer answer =
        heartbeats.record(
            device,
            context.appVersion(),
            new Heartbeat(
                request.queueDepth(),
                request.blockedItems(),
                request.printerStatus() == null ? null : request.printerStatus().name(),
                request.freeDiskMb(),
                request.lastPullAt(),
                request.lastPushAt(),
                request.sentAt()));
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(new HeartbeatAnswer(answer.minimumAppVersion(), answer.serverTime(), List.of()));
  }

  /** The receipt printer, as the register sees it. */
  enum PrinterStatus {
    OK,
    PAPER_LOW,
    OFFLINE
  }

  /**
   * What the register reports.
   *
   * @param queueDepth sales and other facts waiting to be sent
   * @param blockedItems outbox items it stopped retrying
   * @param printerStatus left out when it has no printer
   * @param freeDiskMb free disk space, in MB
   * @param lastPullAt its last successful pull
   * @param lastPushAt its last successful push
   * @param sentAt its own clock now, so support sees how far off it is
   */
  record HeartbeatRequest(
      @NotNull @Min(0) @Max(1_000_000) Integer queueDepth,
      @Min(0) @Max(1_000_000) Integer blockedItems,
      PrinterStatus printerStatus,
      @Min(0) @Max(1_000_000_000L) Long freeDiskMb,
      Instant lastPullAt,
      Instant lastPushAt,
      Instant sentAt) {}

  /**
   * Something support asks the register to do (SUPP-04).
   *
   * @param type RESYNC (a full re-sync) or UPLOAD_LOGS
   */
  record HeartbeatCommand(String type) {}

  /**
   * The server's answer.
   *
   * @param minimumAppVersion the oldest app version the server works with; null for none. Below it,
   *     the register must update.
   * @param serverTime the server's clock
   * @param commands what support asks the register to do; empty until the support console has them
   */
  record HeartbeatAnswer(
      String minimumAppVersion, Instant serverTime, List<HeartbeatCommand> commands) {}
}
