package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.devcity.retailos.iam.internal.repository.TokenVersionRepository;
import com.devcity.retailos.platform.time.BusinessCalendar;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AUTN-12: a token's version must be the person's; versions are kept 15 seconds. */
class TokenVersionsTest {

  final RateLimiterTest.TestClock clock = new RateLimiterTest.TestClock();
  final TokenVersionRepository repository = mock(TokenVersionRepository.class);
  final TokenVersions versions =
      new TokenVersions(
          repository,
          new BusinessCalendar(clock, ZoneId.of("Asia/Colombo")),
          Duration.ofSeconds(15));
  final UUID shop = UUID.randomUUID();
  final UUID nimal = UUID.randomUUID();

  @Test
  void onlyThePersonsCurrentVersionIsGood() {
    when(repository.current(nimal)).thenReturn(Optional.of(3));

    assertThat(versions.isCurrent(shop, nimal, 3)).isTrue();
    assertThat(versions.isCurrent(shop, nimal, 2)).isFalse();
  }

  @Test
  void someoneTurnedOffHasNoGoodVersion() {
    when(repository.current(nimal)).thenReturn(Optional.empty());

    assertThat(versions.isCurrent(shop, nimal, 0)).isFalse();
  }

  @Test
  void aVersionIsKept15SecondsThenReadAgain() {
    when(repository.current(nimal)).thenReturn(Optional.of(3));
    versions.isCurrent(shop, nimal, 3);
    clock.pass(Duration.ofSeconds(14));
    versions.isCurrent(shop, nimal, 3);
    verify(repository, times(1)).current(nimal);

    when(repository.current(nimal)).thenReturn(Optional.of(4));
    clock.pass(Duration.ofSeconds(1));

    assertThat(versions.isCurrent(shop, nimal, 3)).isFalse();
    verify(repository, times(2)).current(nimal);
  }

  @Test
  void raisingItHereTakesEffectAtOnce() {
    when(repository.current(nimal)).thenReturn(Optional.of(3));
    assertThat(versions.isCurrent(shop, nimal, 3)).isTrue();

    when(repository.current(nimal)).thenReturn(Optional.of(4));
    versions.raise(shop, nimal);

    verify(repository).raise(nimal);
    assertThat(versions.knows(shop, nimal)).isFalse();
    assertThat(versions.isCurrent(shop, nimal, 3)).isFalse();
  }
}
