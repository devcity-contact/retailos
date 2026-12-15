package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.config.EnvironmentName;
import com.devcity.retailos.platform.config.RetailOsProperties;
import java.net.URI;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AUTN-08: two-step secrets are encrypted for one person's row, under MFA_ENCRYPTION_KEY. */
class TwoStepSecretsTest {

  static RetailOsProperties in(EnvironmentName environment) {
    return new RetailOsProperties(
        environment,
        ZoneId.of("Asia/Colombo"),
        new RetailOsProperties.Web(List.of(URI.create("https://admin.example.lk"))));
  }

  static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

  final TwoStepSecrets secrets = new TwoStepSecrets(KEY, in(EnvironmentName.STAGING));
  final UUID nimal = UUID.randomUUID();
  final byte[] secret = "12345678901234567890".getBytes();

  @Test
  void decryptsForTheSamePersonOnly() {
    byte[] stored = secrets.encrypt(nimal, secret);

    assertThat(secrets.decrypt(nimal, stored)).isEqualTo(secret);
    assertThat(stored).hasSize(1 + 12 + 20 + 16);
    assertThat(new String(stored, java.nio.charset.StandardCharsets.ISO_8859_1))
        .doesNotContain("12345678901234567890");
    assertThatThrownBy(() -> secrets.decrypt(UUID.randomUUID(), stored))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageNotContaining("12345");
  }

  @Test
  void eachEncryptionIsDifferent() {
    assertThat(secrets.encrypt(nimal, secret)).isNotEqualTo(secrets.encrypt(nimal, secret));
  }

  @Test
  void aChangedValueOrAnotherKeyDoesntDecrypt() {
    byte[] stored = secrets.encrypt(nimal, secret);
    stored[stored.length - 1] ^= 1;
    assertThatThrownBy(() -> secrets.decrypt(nimal, stored))
        .isInstanceOf(IllegalStateException.class);

    byte[] other = new TwoStepSecrets("", in(EnvironmentName.TEST)).encrypt(nimal, secret);
    assertThatThrownBy(() -> secrets.decrypt(nimal, other))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void stagingAndProductionNeedTheKey() {
    assertThatThrownBy(() -> new TwoStepSecrets("", in(EnvironmentName.PROD)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("MFA_ENCRYPTION_KEY is not set")
        .hasMessageContaining("openssl rand -base64 32");
  }

  @Test
  void theKeyMustBe32BytesOfBase64() {
    assertThatThrownBy(() -> new TwoStepSecrets("not base64!", in(EnvironmentName.STAGING)))
        .hasMessageContaining("isn't base64");
    assertThatThrownBy(() ->
            new TwoStepSecrets(
                Base64.getEncoder().encodeToString(new byte[16]), in(EnvironmentName.STAGING)))
        .hasMessageContaining("must be 32 bytes");
  }
}
