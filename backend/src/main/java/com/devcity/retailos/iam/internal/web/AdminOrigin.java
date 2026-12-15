package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.platform.config.RetailOsProperties;
import com.devcity.retailos.platform.error.DomainException;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Filter 6 of ../Doc/security.html#filters for the refresh cookie's endpoints, refresh (AUTN-10)
 * and sign-out (AUTN-11): the request's {@code Origin} must be the admin web app's. With the
 * cookie's {@code SameSite=Strict}, that stops requests from other sites. Another site's origin is
 * refused earlier by CORS; a request with none gets {@code 403 AUTH-008} here.
 */
@Component
class AdminOrigin {

  private final List<String> origins;

  AdminOrigin(RetailOsProperties properties) {
    this.origins =
        properties.web().allowedOrigins().stream()
            .map(uri -> uri.toString().replaceAll("/$", ""))
            .toList();
  }

  /**
   * @throws DomainException {@code AUTH-008} when the origin isn't the admin web app's
   */
  void require(String origin) {
    if (origin == null || !origins.contains(origin)) {
      throw new DomainException(IamError.CROSS_SITE_REFUSED);
    }
  }
}
