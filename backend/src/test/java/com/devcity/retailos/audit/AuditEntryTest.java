package com.devcity.retailos.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AUDT-01: what an audit entry may say. */
class AuditEntryTest {

  @Test
  void anEntryCarriesWhatItIsGiven() {
    UUID role = UUID.randomUUID();
    UUID manager = UUID.randomUUID();
    Instant when = Instant.parse("2026-12-17T09:30:00Z");

    AuditEntry entry =
        AuditEntry.of("role.changed", "role", role)
            .before(Map.of("name", "Till"))
            .after(Map.of("name", "Till team"))
            .reason("  New name  ")
            .approvedBy(manager)
            .at(when);

    assertThat(entry.entityId()).isEqualTo(role);
    assertThat(entry.after()).isEqualTo(Map.of("name", "Till team"));
    assertThat(entry.reason()).isEqualTo("New name");
    assertThat(entry.approverId()).isEqualTo(manager);
    assertThat(entry.occurredAt()).isEqualTo(when);
    assertThat(entry.actorId()).isNull();
  }

  @Test
  void anActionIsEntityDotVerbInLowerCase() {
    assertThat(AuditEntry.of("sign_in.failed", "app_user", null).action())
        .isEqualTo("sign_in.failed");
    assertThatThrownBy(() -> AuditEntry.of("RoleChanged", "role", null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> AuditEntry.of("role", "role", null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> AuditEntry.of("role.changed", "Role", null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aBlankReasonIsNoneAndALongOneIsCut() {
    assertThat(AuditEntry.of("sale.voided", "sale", null).reason("   ").reason()).isNull();
    assertThat(AuditEntry.of("sale.voided", "sale", null).reason("x".repeat(900)).reason())
        .hasSize(AuditEntry.MAX_REASON);
  }
}
