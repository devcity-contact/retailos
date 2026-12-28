package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * AUTN-09: a refresh token names its shop first; anything else isn't one. ADMA-11: each sign-in
 * keeps the browser that asked, as it said, cut to its limit.
 */
class SessionServiceTest {

  @Test
  void theShopComesFromTheFrontOfTheToken() {
    UUID shop = UUID.randomUUID();

    assertThat(SessionService.tenantOf(shop + ".abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG"))
        .isEqualTo(shop);
  }

  @Test
  void anythingElseIsNotARefreshToken() {
    assertThat(SessionService.tenantOf(null)).isNull();
    assertThat(SessionService.tenantOf("")).isNull();
    assertThat(SessionService.tenantOf("not-a-uuid-at-all-but-thirty-six-ch.secret")).isNull();
    assertThat(SessionService.tenantOf(UUID.randomUUID().toString())).isNull();
    assertThat(SessionService.tenantOf(UUID.randomUUID() + "." + "x".repeat(300))).isNull();
  }

  @Test
  void onlyTheHashIsStored() {
    String token = UUID.randomUUID() + ".secret-part";

    assertThat(SessionService.hash(token)).hasSize(64).doesNotContain("secret");
    assertThat(SessionService.hash(token)).isEqualTo(SessionService.hash(token));
  }

  @Test
  void theBrowserIsKeptAsItSaidUpToItsLimit() {
    assertThat(SessionService.userAgent(null)).isNull();
    assertThat(SessionService.userAgent("   ")).isNull();
    assertThat(SessionService.userAgent("  Mozilla/5.0 (Windows NT 10.0) Edg/131.0  "))
        .isEqualTo("Mozilla/5.0 (Windows NT 10.0) Edg/131.0");
    assertThat(SessionService.userAgent("x".repeat(500))).hasSize(SessionService.USER_AGENT_LENGTH);
  }
}
