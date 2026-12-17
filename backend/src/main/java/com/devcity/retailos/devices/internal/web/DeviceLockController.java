package com.devcity.retailos.devices.internal.web;

import com.devcity.retailos.devices.internal.service.DeviceLockService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Remote lock and unlock of a register's device (DEVC-06, screen A-83), for someone who manages
 * devices at its branch.
 */
@RestController
class DeviceLockController {

  private final DeviceLockService devices;

  DeviceLockController(DeviceLockService devices) {
    this.devices = devices;
  }

  @PostMapping(path = "/api/v1/devices/{id}/lock", consumes = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'device.manage')")
  public ResponseEntity<Void> lockDevice(
      @PathVariable UUID id, @Valid @RequestBody DeviceLockRequest request) {
    devices.lock(devices.branchOf(id), id, request.reason());
    return ResponseEntity.noContent().build();
  }

  @PostMapping(path = "/api/v1/devices/{id}/unlock", consumes = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'device.manage')")
  public ResponseEntity<Void> unlockDevice(
      @PathVariable UUID id, @Valid @RequestBody DeviceLockRequest request) {
    devices.unlock(devices.branchOf(id), id, request.reason());
    return ResponseEntity.noContent().build();
  }

  /**
   * Why the device is locked or unlocked, for the audit log.
   *
   * @param reason e.g. "Tablet stolen from the counter"
   */
  record DeviceLockRequest(@NotBlank @Size(max = 500) String reason) {}
}
