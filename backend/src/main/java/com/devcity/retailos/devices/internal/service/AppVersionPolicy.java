package com.devcity.retailos.devices.internal.service;

import com.devcity.retailos.devices.internal.model.AppVersion;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The oldest register app version this server works with (DEVC-05): {@code
 * retailos.devices.minimum-app-version}, set to N-1 each release; empty, none. Registers below it
 * are refused (AppVersionInterceptor) and told so in their heartbeat (DEVC-07).
 */
@Component
public class AppVersionPolicy {

  private final AppVersion minimum;

  /**
   * @throws IllegalArgumentException for a minimum that isn't a version, so the application doesn't
   *     start
   */
  public AppVersionPolicy(@Value("${retailos.devices.minimum-app-version:}") String minimum) {
    this.minimum = minimum == null || minimum.isBlank() ? null : AppVersion.parse(minimum.strip());
  }

  public Optional<AppVersion> minimum() {
    return Optional.ofNullable(minimum);
  }
}
