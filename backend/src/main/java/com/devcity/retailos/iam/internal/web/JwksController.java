package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.service.SigningKeys;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The public keys that verify access tokens (AUTN-03): {@code GET /api/v1/.well-known/jwks.json},
 * the current signing key and the previous one, as a JSON Web Key Set (RFC 7517). Only public
 * halves: {@code d} is never in it. Open to everyone, like any JWKS; caches may keep it 5 minutes.
 */
@RestController
class JwksController {

  private final SigningKeys keys;

  JwksController(SigningKeys keys) {
    this.keys = keys;
  }

  @GetMapping(path = "/api/v1/.well-known/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("permitAll()")
  public ResponseEntity<JwkSetView> jwks() {
    List<JwkView> views = keys.publicKeys().getKeys().stream().map(JwksController::view).toList();
    return ResponseEntity.ok()
        .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
        .body(new JwkSetView(views));
  }

  private static JwkView view(JWK key) {
    ECKey ec = key.toECKey();
    return new JwkView(
        "EC",
        ec.getCurve().getName(),
        ec.getX().toString(),
        ec.getY().toString(),
        ec.getKeyID(),
        "sig",
        "ES256");
  }

  /**
   * A JSON Web Key Set.
   *
   * @param keys the current key first, then the previous one if there is one
   */
  record JwkSetView(List<JwkView> keys) {}

  /**
   * One public key (RFC 7517, 7518).
   *
   * @param kty key type: EC
   * @param crv curve: P-256
   * @param x the public point's x, base64url
   * @param y the public point's y, base64url
   * @param kid the key id, its RFC 7638 thumbprint; a token's header names it
   * @param use what it is for: sig
   * @param alg the algorithm: ES256
   */
  record JwkView(String kty, String crv, String x, String y, String kid, String use, String alg) {}
}
