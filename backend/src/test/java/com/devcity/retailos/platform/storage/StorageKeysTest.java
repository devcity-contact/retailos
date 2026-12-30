package com.devcity.retailos.platform.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CATL-07, INV-01: every file key is under its shop's prefix and can't climb out of it. */
class StorageKeysTest {

  static final UUID SHOP = UUID.fromString("0190a7c4-0000-7000-8000-000000000001");

  @ParameterizedTest
  @ValueSource(
      strings = {"image.jpg", "products/0190a7c4/image.jpg", "snapshots/v1/catalog.json.gz"})
  void aKeyIsStoredUnderItsShop(String key) {
    assertThat(StorageKeys.of(SHOP, key)).isEqualTo("tenants/" + SHOP + "/" + key);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "/products/image.jpg",
        "products//image.jpg",
        "products/",
        "../0190a7c4-0000-7000-8000-000000000002/image.jpg",
        "products/../../image.jpg",
        "products/./image.jpg",
        ".",
        "..",
        "products/image 1.jpg",
        "products\\\\image.jpg",
        "products/image.jpg?x=1",
        "tenants/%2e%2e/image.jpg"
      })
  void aKeyThatCouldLeaveItsShopIsRefused(String key) {
    assertThatThrownBy(() -> StorageKeys.of(SHOP, key))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aKeyIsAtMost400Characters() {
    assertThat(StorageKeys.of(SHOP, "a".repeat(400))).endsWith("a".repeat(400));
    assertThatThrownBy(() -> StorageKeys.of(SHOP, "a".repeat(401)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void withoutAShopNoKey() {
    assertThatThrownBy(() -> StorageKeys.of(null, "image.jpg"))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> StorageKeys.ofCurrentShop("image.jpg"))
        .isInstanceOf(IllegalStateException.class);
  }
}
