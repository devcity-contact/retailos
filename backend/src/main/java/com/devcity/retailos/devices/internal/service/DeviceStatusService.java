package com.devcity.retailos.devices.internal.service;

import com.devcity.retailos.devices.internal.repository.DeviceRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Whether a device may still be used (DEVC-04): active, as opposed to locked or retired. */
@Service
public class DeviceStatusService {

  private final DeviceRepository devices;

  public DeviceStatusService(DeviceRepository devices) {
    this.devices = devices;
  }

  /** The current shop's device is active; false for one locked, retired or not the shop's. */
  @Transactional(readOnly = true)
  public boolean active(UUID deviceId) {
    return devices.status(deviceId).map("ACTIVE"::equals).orElse(false);
  }
}
