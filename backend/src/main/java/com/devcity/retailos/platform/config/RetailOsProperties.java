package com.devcity.retailos.platform.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.ZoneId;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * RetailOS's own settings, under {@code retailos.*} in the application*.yml files (SET-07). Checked
 * when the application starts: a missing or wrong value stops it with a clear message.
 *
 * @param environment which environment this is, set by the profile (local, test, staging, prod)
 * @param timeZone the time zone business dates follow (INV-15)
 * @param web settings for the admin web app
 */
@Validated
@ConfigurationProperties("retailos")
public record RetailOsProperties(
    @NotNull(
            message =
                "choose an environment profile: SPRING_PROFILES_ACTIVE=local, test, staging or"
                    + " prod")
        EnvironmentName environment,
    @NotNull ZoneId timeZone,
    @NotNull @Valid Web web) {

  /**
   * @param allowedOrigins where the admin web app is served from; the only origins allowed to call
   *     the API
   */
  public record Web(@NotEmpty List<URI> allowedOrigins) {}
}
