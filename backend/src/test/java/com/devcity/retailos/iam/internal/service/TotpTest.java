package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.time.BusinessCalendar;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** AUTN-08: RFC 6238's own test vectors, the window either side, and no code used twice. */
class TotpTest {

  static final byte[] RFC_SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
  static final Instant NOW = Instant.parse("2026-12-15T09:00:10Z");

  final Totp totp =
      new Totp(new BusinessCalendar(Clock.fixed(NOW, ZoneOffset.UTC), ZoneId.of("Asia/Colombo")));

  /** RFC 6238 appendix B, SHA-1, 8 digits. */
  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "59, 94287082",
    "1111111109, 07081804",
    "1111111111, 14050471",
    "1234567890, 89005924",
    "2000000000, 69279037",
    "20000000000, 65353130"
  })
  void matchesTheRfcTestVectors(long seconds, String code) {
    assertThat(Totp.code(RFC_SECRET, Totp.step(Instant.ofEpochSecond(seconds)), 8)).isEqualTo(code);
    assertThat(Totp.code(RFC_SECRET, Totp.step(Instant.ofEpochSecond(seconds))))
        .isEqualTo(code.substring(2));
  }

  @Test
  void writesTheSecretInBase32() {
    assertThat(Totp.base32(RFC_SECRET)).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
  }

  @Test
  void acceptsTheCurrentStepAndOneEitherSide() {
    long now = Totp.step(NOW);

    for (long step = now - 1; step <= now + 1; step++) {
      assertThat(totp.accepts(RFC_SECRET, Totp.code(RFC_SECRET, step), null)).hasValue(step);
    }
    assertThat(totp.accepts(RFC_SECRET, Totp.code(RFC_SECRET, now - 2), null)).isEmpty();
    assertThat(totp.accepts(RFC_SECRET, Totp.code(RFC_SECRET, now + 2), null)).isEmpty();
  }

  @Test
  void neverAcceptsAStepAlreadyUsedOrAnEarlierOne() {
    long now = Totp.step(NOW);

    assertThat(totp.accepts(RFC_SECRET, Totp.code(RFC_SECRET, now), now)).isEmpty();
    assertThat(totp.accepts(RFC_SECRET, Totp.code(RFC_SECRET, now - 1), now)).isEmpty();
    assertThat(totp.accepts(RFC_SECRET, Totp.code(RFC_SECRET, now + 1), now)).hasValue(now + 1);
  }

  @Test
  void refusesAnythingButSixDigits() {
    assertThat(totp.accepts(RFC_SECRET, null, null)).isEmpty();
    assertThat(totp.accepts(RFC_SECRET, "12345", null)).isEmpty();
    assertThat(totp.accepts(RFC_SECRET, "12345a", null)).isEmpty();
  }

  @Test
  void theAddressNamesRetailOsAndTheAccount() {
    assertThat(totp.uri("nimal@shop.lk", RFC_SECRET))
        .isEqualTo(
            // RFC 6238's published test secret, not a real one (allowed in .gitleaks.toml).
            "otpauth://totp/RetailOS%3Animal%40shop.lk?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
                + "&issuer=RetailOS&algorithm=SHA1&digits=6&period=30");
  }

  @Test
  void newSecretsAre160RandomBits() {
    assertThat(totp.newSecret()).hasSize(20).isNotEqualTo(totp.newSecret());
  }
}
