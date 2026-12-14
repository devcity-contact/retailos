package com.devcity.retailos.platform.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * CORE-12: stored events are JSON with the API's rules (money as strings, INV-03), and an event
 * stored by a newer release, with a field this one doesn't know, can still be read (INV-13).
 */
class JsonEventSerializerTest {

  record ItemSold(
      UUID eventId, Instant occurredAt, UUID tenantId, UUID saleId, Money total, Quantity quantity)
      implements DomainEvent {}

  static final ItemSold EVENT =
      new ItemSold(
          UUID.fromString("0193f6c2-0000-7000-8000-000000000001"),
          Instant.parse("2026-12-10T04:12:09.120Z"),
          UUID.fromString("0193f6c2-0000-7000-8000-0000000000aa"),
          UUID.fromString("0193f6c2-0000-7000-8000-000000000002"),
          Money.of("1250.5"),
          Quantity.of("0.25"));

  final JsonEventSerializer serializer = new JsonEventSerializer();

  @Test
  void writesMoneyAndQuantitiesAsStrings() {
    String json = (String) serializer.serialize(EVENT);

    assertThat(json)
        .contains("\"total\":\"1250.5000\"")
        .contains("\"quantity\":\"0.250\"")
        .contains("\"occurredAt\":\"2026-12-10T04:12:09.120Z\"")
        .contains("\"eventId\":\"0193f6c2-0000-7000-8000-000000000001\"")
        .contains("\"tenantId\":\"0193f6c2-0000-7000-8000-0000000000aa\"");
  }

  @Test
  void readsBackTheSameEvent() {
    assertThat(serializer.deserialize(serializer.serialize(EVENT), ItemSold.class))
        .isEqualTo(EVENT);
  }

  @Test
  void ignoresAFieldAddedByANewerRelease() {
    String newer =
        ((String) serializer.serialize(EVENT)).replace("{", "{\"loyaltyPoints\":\"12\",");

    assertThat(serializer.deserialize(newer, ItemSold.class)).isEqualTo(EVENT);
  }

  @Test
  void stillRefusesMoneyAsANumber() {
    String number = ((String) serializer.serialize(EVENT)).replace("\"1250.5000\"", "1250.5");

    assertThatThrownBy(() -> serializer.deserialize(number, ItemSold.class))
        .hasMessageContaining("never a number");
  }
}
