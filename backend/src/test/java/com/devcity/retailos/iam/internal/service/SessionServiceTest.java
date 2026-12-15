package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AUTN-09: a refresh token names its shop first; anything else isn't one. */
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
}
