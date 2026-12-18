package com.devcity.retailos.tenancy.internal.web;

import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.StoredLogo;
import com.devcity.retailos.tenancy.internal.service.LogoService;
import java.io.IOException;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MultipartFile;

/**
 * The business logo (BIZ-03): an owner ({@code tenant.settings} in every branch) uploads a PNG or
 * JPEG, and anyone signed in to the shop fetches it, to show or print. It is served with its own
 * type, {@code nosniff} and its hash as the ETag, as an inline download named {@code logo}.
 */
@RestController
class LogoController {

  private final LogoService logos;

  LogoController(LogoService logos) {
    this.logos = logos;
  }

  @PostMapping(
      path = "/api/v1/tenant/logo",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.settings')")
  public LogoView uploadLogo(@RequestParam("file") MultipartFile file) throws IOException {
    if (file.isEmpty()) {
      throw new InvalidRequestException("file", InvalidField.REQUIRED);
    }
    StoredLogo saved =
        logos.upload(
            RequestContext.current().map(RequestContext::userId).orElse(null), file.getBytes());
    return LogoView.of(saved);
  }

  /**
   * The image, PNG or JPEG; 304 when the caller's {@code If-None-Match} is the logo's hash. An
   * error still answers as Problem Details: its content type is set, so it isn't negotiated.
   */
  @GetMapping(
      path = "/api/v1/tenant/logo",
      produces = {MediaType.IMAGE_PNG_VALUE, MediaType.IMAGE_JPEG_VALUE})
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<byte[]> getLogo(WebRequest request) {
    StoredLogo logo = logos.logo().orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    String etag = "\"" + logo.sha256() + "\"";
    if (request.checkNotModified(etag)) {
      return null;
    }
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(logo.contentType()))
        .eTag(etag)
        .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
        .header("X-Content-Type-Options", "nosniff")
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.inline()
                .filename(logo.contentType().equals("image/png") ? "logo.png" : "logo.jpg")
                .build()
                .toString())
        .body(logo.content());
  }

  /**
   * The uploaded logo.
   *
   * @param logoUrl where to fetch it; its version changes with each upload
   * @param contentType image/png or image/jpeg
   */
  record LogoView(String logoUrl, String contentType, int sizeBytes) {

    static LogoView of(StoredLogo logo) {
      return new LogoView(logo.url(), logo.contentType(), logo.sizeBytes());
    }
  }
}
