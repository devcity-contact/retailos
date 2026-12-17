package com.devcity.retailos.devices.internal.service;

import com.devcity.retailos.devices.internal.model.AppVersion;
import com.devcity.retailos.devices.internal.model.Attention;
import com.devcity.retailos.devices.internal.model.DeviceRow;
import com.devcity.retailos.devices.internal.model.DeviceSummary;
import com.devcity.retailos.devices.internal.model.HeartbeatRow;
import com.devcity.retailos.devices.internal.repository.DeviceRepository;
import com.devcity.retailos.devices.internal.repository.HeartbeatRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.tenancy.RegisterSummary;
import com.devcity.retailos.tenancy.TenancyApi;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's devices and how each is doing (DEVC-08, screen A-83): its register, version, last
 * contact and last heartbeat, and why it needs help, if it does.
 */
@Service
public class DeviceListService {

  /** In touch within this long: online. A register sends a heartbeat every minute or so. */
  static final Duration ONLINE_WITHIN = Duration.ofMinutes(5);

  /** No contact for longer than this needs help. */
  static final Duration LONG_OFFLINE = Duration.ofDays(1);

  /** A clock further off than this needs fixing. */
  static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(5);

  /** How many heartbeats a device's detail shows: about the last hour. */
  static final int RECENT = 60;

  private final DeviceRepository devices;
  private final HeartbeatRepository heartbeats;
  private final TenancyApi tenancy;
  private final AppVersionPolicy versions;
  private final BusinessCalendar calendar;

  public DeviceListService(
      DeviceRepository devices,
      HeartbeatRepository heartbeats,
      TenancyApi tenancy,
      AppVersionPolicy versions,
      BusinessCalendar calendar) {
    this.devices = devices;
    this.heartbeats = heartbeats;
    this.tenancy = tenancy;
    this.versions = versions;
    this.calendar = calendar;
  }

  /** A device with its recent heartbeats, newest first. */
  public record DeviceDetail(DeviceSummary device, List<HeartbeatRow> recentHeartbeats) {

    public DeviceDetail {
      recentHeartbeats = List.copyOf(recentHeartbeats);
    }
  }

  /**
   * The shop's devices that aren't retired, on its active registers, by register code. The caller
   * filters them to the branches they may see.
   */
  @Transactional(readOnly = true)
  public List<DeviceSummary> list() {
    Map<UUID, RegisterSummary> registers =
        tenancy.activeRegisters().stream()
            .collect(Collectors.toMap(RegisterSummary::id, Function.identity()));
    Instant now = calendar.now();
    return devices.current().stream()
        .filter(device -> registers.containsKey(device.registerId()))
        .map(device -> summary(device, registers.get(device.registerId()), now))
        .sorted(Comparator.comparing(DeviceSummary::registerCode))
        .toList();
  }

  /**
   * The branch of the device's register, so the caller can be checked against it.
   *
   * @throws DomainException {@code 404 REQ-001} for a device the shop doesn't have, or one of a
   *     deactivated register
   */
  @Transactional(readOnly = true)
  public UUID branchOf(UUID deviceId) {
    return devices
        .one(deviceId)
        .flatMap(device -> tenancy.activeRegisterBranch(device.registerId()))
        .orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  /** One device, retired or not, which is in that branch. */
  @Transactional(readOnly = true)
  @PreAuthorize("hasPermission(#branchId, 'device.manage')")
  public DeviceDetail one(UUID branchId, UUID deviceId) {
    DeviceRow device =
        devices.one(deviceId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    RegisterSummary register =
        tenancy
            .activeRegister(device.registerId())
            .filter(found -> found.branchId().equals(branchId))
            .orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    return new DeviceDetail(
        summary(device, register, calendar.now()), heartbeats.recent(deviceId, RECENT));
  }

  private DeviceSummary summary(DeviceRow device, RegisterSummary register, Instant now) {
    Instant contact = device.lastSeenAt() != null ? device.lastSeenAt() : device.enrolledAt();
    boolean online =
        device.lastSeenAt() != null && !device.lastSeenAt().isBefore(now.minus(ONLINE_WITHIN));
    return new DeviceSummary(
        device,
        register.branchCode() + "-" + register.code(),
        register.name(),
        register.branchId(),
        online,
        attention(device, online, contact, now));
  }

  private List<Attention> attention(
      DeviceRow device, boolean online, Instant contact, Instant now) {
    List<Attention> reasons = new ArrayList<>();
    HeartbeatRow beat = device.lastHeartbeat();
    if ("LOCKED".equals(device.status())) {
      reasons.add(Attention.LOCKED);
    }
    if (!"RETIRED".equals(device.status())) {
      if (contact != null && contact.isBefore(now.minus(LONG_OFFLINE))) {
        reasons.add(Attention.OFFLINE_OVER_A_DAY);
      }
      if (!online && beat != null && beat.queueDepth() > 0) {
        reasons.add(Attention.SALES_WAITING_OFFLINE);
      }
      if (beat != null && beat.blockedItems() != null && beat.blockedItems() > 0) {
        reasons.add(Attention.BLOCKED_ITEMS);
      }
      if (belowMinimum(device.appVersion())) {
        reasons.add(Attention.BELOW_MINIMUM_VERSION);
      }
      if (beat != null
          && beat.clockSkewMs() != null
          && Math.abs(beat.clockSkewMs()) > CLOCK_TOLERANCE.toMillis()) {
        reasons.add(Attention.CLOCK_OFF);
      }
    }
    return reasons;
  }

  private boolean belowMinimum(String appVersion) {
    if (appVersion == null) {
      return false;
    }
    try {
      AppVersion version = AppVersion.parse(appVersion);
      return versions.minimum().map(minimum -> version.compareTo(minimum) < 0).orElse(false);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }
}
