package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.iam.internal.service.PinService;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.error.TooManyRequestsException;
import com.devcity.retailos.testdata.TestShop;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * AUTN-16, as {@code retailos_app} under row-level security: a PIN is stored as an Argon2id hash, a
 * right one passes and a wrong one doesn't, five wrong ones lock the register, and a PIN can't be
 * set for another shop's person. Each step runs in its own rolled-back transaction, so the PIN is
 * set as the owner login where a later step needs it.
 */
class PinIT extends IntegrationTest {

  @Autowired PinService pins;

  TestShop shop;
  UUID kumari;

  @BeforeEach
  void aCashier() {
    shop = aShop("PIN shop");
    kumari = shop.user("Kumari Silva");
  }

  /** Sets Kumari's PIN for good, through the service, and returns the stored hash. */
  String setPinForGood(String pin) {
    String hash =
        asApp(
            shop.tenant(),
            db -> {
              pins.setPin(kumari, pin);
              return db.sql("select pin_hash from app_user where id = :id")
                  .param("id", kumari)
                  .query(String.class)
                  .single();
            });
    jdbc.sql("update app_user set pin_hash = :hash where id = :id")
        .param("hash", hash)
        .param("id", kumari)
        .update();
    return hash;
  }

  void check(UUID register, String pin) {
    asApp(
        shop.tenant(),
        db -> {
          pins.checkPin(register, kumari, pin);
          return null;
        });
  }

  @Test
  void aPinIsStoredAsAnArgon2idHash() {
    String hash = setPinForGood("7392");

    assertThat(hash).startsWith("$argon2id$").doesNotContain("7392");
  }

  @Test
  void theRightPinPassesAndAWrongOneDoesnt() {
    setPinForGood("7392");
    UUID register = UUID.randomUUID();

    check(register, "7392");
    assertThatThrownBy(() -> check(register, "7393"))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).error().code())
        .isEqualTo("AUTH-010");
  }

  @Test
  void someoneWithoutAPinCantSignInWithOne() {
    assertThatThrownBy(() -> check(UUID.randomUUID(), "7392")).isInstanceOf(DomainException.class);
  }

  @Test
  void fiveWrongPinsLockTheRegisterEvenForTheRightOne() {
    setPinForGood("7392");
    UUID register = UUID.randomUUID();
    for (int i = 0; i < 5; i++) {
      assertThatThrownBy(() -> check(register, "0001")).isInstanceOf(DomainException.class);
    }

    assertThatThrownBy(() -> check(register, "7392")).isInstanceOf(TooManyRequestsException.class);
    check(UUID.randomUUID(), "7392");
  }

  @Test
  void aSimplePinIsRefused() {
    assertThatThrownBy(() ->
            asApp(
                shop.tenant(),
                db -> {
                  pins.setPin(kumari, "1234");
                  return null;
                }))
        .isInstanceOf(InvalidRequestException.class);
  }

  @Test
  void anotherShopCantSetThisShopsPin() {
    UUID otherShop = newShop("Another shop");

    assertThatThrownBy(() ->
            asApp(
                otherShop,
                db -> {
                  pins.setPin(kumari, "7392");
                  return null;
                }))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).error().code())
        .isEqualTo("REQ-001");
  }
}
