package com.devcity.retailos.devices.internal.web;

import com.devcity.retailos.devices.internal.service.EnrollService;
import com.devcity.retailos.devices.internal.service.EnrollService.Enrolled;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Enrolling a register with a one-time code, from screen R-01 (DEVC-03). Open to anyone: the code
 * is the proof, and the path is rate limited per address like sign-in.
 */
@RestController
class DevicesController {

  private final EnrollService enroll;

  DevicesController(EnrollService enroll) {
    this.enroll = enroll;
  }

  @PostMapping(
      path = "/api/v1/devices/enroll",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("permitAll()")
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<EnrolledView> enrollDevice(@Valid @RequestBody EnrollRequest request) {
    Enrolled enrolled =
        enroll.enroll(
            request.code(), request.publicKey(), request.platform().name(), request.appVersion());
    return ResponseEntity.status(HttpStatus.CREATED)
        .cacheControl(CacheControl.noStore())
        .body(
            new EnrolledView(
                enrolled.deviceId(),
                enrolled.tenantId(),
                enrolled.registerId(),
                enrolled.registerCode(),
                enrolled.branchId(),
                enrolled.branchCode(),
                enrolled.nextReceiptSeq()));
  }

  /** Which kind of register app is enrolling. */
  enum Platform {
    WINDOWS,
    ANDROID
  }

  /**
   * A register enrolling.
   *
   * @param code the one-time code a manager gave, e.g. K7QM-3XZP-9WTB
   * @param publicKey the device's EC P-256 public key, base64 of its SubjectPublicKeyInfo
   * @param appVersion the register app's version, e.g. 1.4.2
   */
  record EnrollRequest(
      @NotBlank @Size(max = 40) String code,
      @NotBlank @Size(max = 1000) String publicKey,
      @NotNull Platform platform,
      @Pattern(regexp = "\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}") String appVersion) {

    @Override
    public String toString() {
      return "EnrollRequest[code=***, platform=" + platform + ", appVersion=" + appVersion + "]";
    }
  }

  /**
   * What a newly enrolled register needs to start.
   *
   * @param deviceId the device's id, sent as X-Device-Id and in its token requests from now on
   * @param nextReceiptSeq the receipt number to start from: 1 on a new register, after the last
   *     seen on a replaced one
   */
  record EnrolledView(
      UUID deviceId,
      UUID tenantId,
      UUID registerId,
      String registerCode,
      UUID branchId,
      String branchCode,
      long nextReceiptSeq) {}
}
