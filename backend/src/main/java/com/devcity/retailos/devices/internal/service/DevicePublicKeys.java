package com.devcity.retailos.devices.internal.service;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * A register's public key (DEVC-03): EC on P-256, as base64 of its SubjectPublicKeyInfo, the form
 * both the Windows app ({@code crypto.exportKey('spki')}) and the Android Keystore ({@code
 * getEncoded()}) give. The device keeps the private key, which signs for its device tokens
 * (DEVC-04, ES256).
 */
public final class DevicePublicKeys {

  /** P-256's order: a key on another curve has another. */
  private static final BigInteger P256_ORDER =
      new BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16);

  /** Far more than a P-256 key's 91 bytes in base64 needs, to refuse junk early. */
  static final int MAX_LENGTH = 1000;

  private DevicePublicKeys() {}

  /**
   * The key in the form it is stored, base64 of its SubjectPublicKeyInfo; {@code null} for anything
   * that isn't an EC public key on P-256.
   */
  public static String normalized(String base64) {
    if (base64 == null || base64.isBlank() || base64.length() > MAX_LENGTH) {
      return null;
    }
    try {
      byte[] encoded = Base64.getDecoder().decode(base64.strip());
      PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(encoded));
      if (!(key instanceof ECPublicKey ec) || !onP256(ec.getParams())) {
        return null;
      }
      return Base64.getEncoder().encodeToString(key.getEncoded());
    } catch (IllegalArgumentException | java.security.GeneralSecurityException e) {
      return null;
    }
  }

  private static boolean onP256(ECParameterSpec params) {
    return params.getOrder().equals(P256_ORDER) && params.getCofactor() == 1;
  }
}
