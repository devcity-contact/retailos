package com.devcity.retailos.devices.internal.web;

import com.devcity.retailos.devices.internal.service.EnrollmentCodeService;
import com.devcity.retailos.devices.internal.service.EnrollmentCodeService.NewCode;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A one-time enrollment code for a register, for screen A-83 (DEVC-02). It needs {@code
 * device.manage} in the register's branch, checked once the register is found. The code is shown
 * once: the answer isn't cached anywhere.
 */
@RestController
class EnrollmentCodesController {

  private final EnrollmentCodeService codes;

  EnrollmentCodesController(EnrollmentCodeService codes) {
    this.codes = codes;
  }

  @PostMapping(
      path = "/api/v1/registers/{id}/enrollment-codes",
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'device.manage')")
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<EnrollmentCodeView> createEnrollmentCode(@PathVariable UUID id) {
    NewCode code = codes.create(codes.branchOf(id), id);
    return ResponseEntity.status(HttpStatus.CREATED)
        .cacheControl(CacheControl.noStore())
        .body(new EnrollmentCodeView(code.registerId(), code.code(), code.expiresAt()));
  }

  /**
   * A new enrollment code, shown once.
   *
   * @param code to type on the new register, e.g. K7QM-3XZP-9WTB
   * @param expiresAt when it stops working: 15 minutes from now
   */
  record EnrollmentCodeView(UUID registerId, String code, Instant expiresAt) {

    @Override
    public String toString() {
      return "EnrollmentCodeView[registerId=" + registerId + ", code=***]";
    }
  }
}
