package com.devcity.retailos.devices.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** DEVC-03: a register's public key is EC on P-256, as base64 SubjectPublicKeyInfo. */
class DevicePublicKeysTest {

  static String ecKey(String curve) throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec(curve));
    return Base64.getEncoder().encodeToString(generator.generateKeyPair().getPublic().getEncoded());
  }

  @Test
  void aP256KeyIsTakenAsItIs() throws Exception {
    String key = ecKey("secp256r1");

    assertThat(DevicePublicKeys.normalized(key)).isEqualTo(key);
    assertThat(DevicePublicKeys.normalized("  " + key + "\n")).isEqualTo(key);
  }

  @Test
  void anyOtherKeyOrTextIsRefused() throws Exception {
    KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
    rsa.initialize(2048);

    assertThat(DevicePublicKeys.normalized(ecKey("secp384r1"))).isNull();
    assertThat(
            DevicePublicKeys.normalized(
                Base64.getEncoder().encodeToString(rsa.generateKeyPair().getPublic().getEncoded())))
        .isNull();
    assertThat(DevicePublicKeys.normalized("not base64 !")).isNull();
    assertThat(DevicePublicKeys.normalized(Base64.getEncoder().encodeToString(new byte[64])))
        .isNull();
    assertThat(DevicePublicKeys.normalized("A".repeat(DevicePublicKeys.MAX_LENGTH + 1))).isNull();
    assertThat(DevicePublicKeys.normalized(null)).isNull();
  }
}
