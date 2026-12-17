package com.devcity.retailos.devices.internal.service;

import com.devcity.retailos.devices.internal.model.AppVersion;
import com.devcity.retailos.devices.internal.model.Heartbeat;
import com.devcity.retailos.devices.internal.repository.DeviceRepository;
import com.devcity.retailos.devices.internal.repository.HeartbeatRepository;
import com.devcity.retailos.platform.time.BusinessCalendar;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A register's heartbeat (DEVC-07, ../Doc/operations.html "Support console"): what it reports is
 * kept for the device list and support, and the device row notes the contact and app version. The
 * answer tells the register the minimum app version and the server's time; the support console's
 * commands (SUPP-04) come in it later.
 */
@Service
public class HeartbeatService {

  private final HeartbeatRepository heartbeats;
  private final DeviceRepository devices;
  private final AppVersionPolicy versions;
  private final BusinessCalendar calendar;

  public HeartbeatService(
      HeartbeatRepository heartbeats,
      DeviceRepository devices,
      AppVersionPolicy versions,
      BusinessCalendar calendar) {
    this.heartbeats = heartbeats;
    this.devices = devices;
    this.versions = versions;
    this.calendar = calendar;
  }

  /**
   * What the server answers.
   *
   * @param minimumAppVersion null when there is none
   */
  public record Answer(String minimumAppVersion, Instant serverTime) {}

  /**
   * Keeps the current shop's device's heartbeat.
   *
   * @param appVersion from {@code X-App-Version}; null if it sent none
   */
  @Transactional
  public Answer record(UUID deviceId, String appVersion, Heartbeat beat) {
    Instant now = calendar.now();
    // How far the register's clock is ahead of the server's (negative: behind).
    Long clockSkewMs =
        beat.sentAt() == null ? null : Duration.between(now, beat.sentAt()).toMillis();
    heartbeats.add(deviceId, now, appVersion, beat, clockSkewMs);
    devices.seen(deviceId, now, appVersion);
    return new Answer(versions.minimum().map(AppVersion::toString).orElse(null), now);
  }
}
