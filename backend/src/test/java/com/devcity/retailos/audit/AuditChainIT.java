package com.devcity.retailos.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.testdata.TestShop;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * AUDT-01 and AUDT-02: the audit writer, under row-level security, and the hash chain the database
 * makes of each shop's entries (V12), checked against the formula on ../Doc/security.html#audit.
 */
class AuditChainIT extends IntegrationTest {

  static final DateTimeFormatter MICROS =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'");

  @Autowired AuditApi audit;

  TestShop shop;
  UUID nimal;
  UUID malini;

  @BeforeEach
  void aShopWithTwoPeople() {
    shop = aShop("Audit shop " + UUID.randomUUID());
    nimal = shop.user("Nimal Perera");
    malini = shop.user("Malini Jayasuriya");
  }

  /** One stored entry, with what its hash is made of. */
  record Stored(
      long seq,
      UUID actor,
      UUID approver,
      UUID device,
      String action,
      String entity,
      UUID entityId,
      String before,
      String after,
      String reason,
      OffsetDateTime occurred,
      byte[] prevHash,
      byte[] hash) {}

  List<Stored> chain(UUID tenant) {
    return jdbc.sql(
            """
            select seq, actor_id as actor, approver_id as approver, device_id as device, action,
                   entity, entity_id, before::text as before, after::text as after, reason,
                   occurred_at as occurred, prev_hash, hash
              from audit_log where tenant_id = :t order by seq
            """)
        .param("t", tenant)
        .query((rs, n) ->
            new Stored(
                rs.getLong("seq"),
                rs.getObject("actor", UUID.class),
                rs.getObject("approver", UUID.class),
                rs.getObject("device", UUID.class),
                rs.getString("action"),
                rs.getString("entity"),
                rs.getObject("entity_id", UUID.class),
                rs.getString("before"),
                rs.getString("after"),
                rs.getString("reason"),
                rs.getObject("occurred", OffsetDateTime.class),
                rs.getBytes("prev_hash"),
                rs.getBytes("hash")))
        .list();
  }

  /**
   * The documented formula (V14), worked out here apart from the database's own function: the
   * previous hash, then the jsonb array of every field as PostgreSQL writes it.
   */
  static byte[] expectedHash(UUID tenant, Stored entry) throws Exception {
    String fields =
        "["
            + String.join(
                ", ",
                quoted(tenant.toString()),
                Long.toString(entry.seq()),
                quoted(MICROS.format(entry.occurred().withOffsetSameInstant(ZoneOffset.UTC))),
                quoted(entry.actor()),
                quoted(entry.approver()),
                quoted(entry.device()),
                quoted(entry.action()),
                quoted(entry.entity()),
                quoted(entry.entityId()),
                entry.before() == null ? "null" : entry.before(),
                entry.after() == null ? "null" : entry.after(),
                quoted(entry.reason()))
            + "]";
    MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
    if (entry.prevHash() != null) {
      sha256.update(entry.prevHash());
    }
    return sha256.digest(fields.getBytes(StandardCharsets.UTF_8));
  }

  /** A value as a JSON string, escaped as jsonb writes it; null as null. */
  static String quoted(Object value) {
    if (value == null) {
      return "null";
    }
    StringBuilder out = new StringBuilder("\"");
    for (char c : value.toString().toCharArray()) {
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\t' -> out.append("\\t");
        default -> out.append(c);
      }
    }
    return out.append('"').toString();
  }

  /** Writes and commits, as a request of the person in the shop does. */
  void recordCommitted(UUID tenant, UUID user, AuditEntry entry) {
    RequestContext.forBackgroundWork(tenant)
        .signedIn(tenant, user, null)
        .run(() ->
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> audit.record(entry)));
  }

  @Test
  void anEntryRecordsWhoDidWhatAndWhy() {
    UUID role = UUID.randomUUID();

    List<Stored> written =
        asUser(
            shop.tenant(),
            nimal,
            () -> {
              audit.record(
                  AuditEntry.of("role.changed", "role", role)
                      .before(Map.of("name", "Till"))
                      .after(Map.of("name", "Till team"))
                      .reason("Clearer name")
                      .approvedBy(malini));
              return chain(shop.tenant());
            });

    assertThat(written).hasSize(1);
    Stored entry = written.getFirst();
    assertThat(entry.actor()).as("the signed-in person").isEqualTo(nimal);
    assertThat(entry.approver()).isEqualTo(malini);
    assertThat(entry.device()).isNull();
    assertThat(entry.action()).isEqualTo("role.changed");
    assertThat(entry.entity()).isEqualTo("role");
    assertThat(entry.entityId()).isEqualTo(role);
    assertThat(entry.before()).isEqualTo("{\"name\": \"Till\"}");
    assertThat(entry.after()).isEqualTo("{\"name\": \"Till team\"}");
    assertThat(entry.reason()).isEqualTo("Clearer name");
    assertThat(entry.prevHash()).as("a shop's first entry").isNull();
  }

  @Test
  void eachEntryIsChainedToTheOneBeforeByTheDocumentedHash() throws Exception {
    List<Stored> chain =
        asUser(
            shop.tenant(),
            nimal,
            () -> {
              audit.record(AuditEntry.of("role.created", "role", UUID.randomUUID()));
              audit.record(
                  AuditEntry.of("user.deactivated", "app_user", malini).after(Map.of("a", 1)));
              audit.record(
                  AuditEntry.of("sign_in.failed", "app_user", null)
                      .reason("Said \"no\" | twice")
                      .approvedBy(malini)
                      .before(List.of("a", "b")));
              return chain(shop.tenant());
            });

    assertThat(chain).hasSize(3);
    for (int i = 0; i < chain.size(); i++) {
      Stored entry = chain.get(i);
      byte[] previous = i == 0 ? null : chain.get(i - 1).hash();
      assertThat(entry.prevHash()).as("entry %d's link", i).isEqualTo(previous);
      assertThat(HexFormat.of().formatHex(entry.hash()))
          .as("entry %d's hash", i)
          .isEqualTo(HexFormat.of().formatHex(expectedHash(shop.tenant(), entry)));
    }
  }

  @Test
  void eachShopHasItsOwnChain() {
    TestShop other = aShop("Other audit shop " + UUID.randomUUID());
    UUID kasun = other.user("Kasun");
    recordCommitted(shop.tenant(), nimal, AuditEntry.of("role.created", "role", null));
    recordCommitted(other.tenant(), kasun, AuditEntry.of("role.created", "role", null));

    assertThat(chain(other.tenant()).getFirst().prevHash()).isNull();
    assertThat(chain(shop.tenant()).getFirst().prevHash()).isNull();
  }

  @Test
  void manyWritersAtOnceStillMakeOneUnbrokenChain() throws Exception {
    int writers = 8;
    int each = 5;
    try (ExecutorService pool = Executors.newFixedThreadPool(writers)) {
      List<Future<?>> done = new ArrayList<>();
      for (int w = 0; w < writers; w++) {
        int writer = w;
        done.add(
            pool.submit(() -> {
              for (int i = 0; i < each; i++) {
                recordCommitted(
                    shop.tenant(),
                    writer % 2 == 0 ? nimal : malini,
                    AuditEntry.of("test.written", "test", null)
                        .after(Map.of("writer", writer, "entry", i)));
              }
            }));
      }
      for (Future<?> future : done) {
        future.get();
      }
    }

    List<Stored> chain = chain(shop.tenant());
    assertThat(chain).hasSize(writers * each);
    for (int i = 1; i < chain.size(); i++) {
      assertThat(Arrays.equals(chain.get(i).prevHash(), chain.get(i - 1).hash()))
          .as("entry %d links to entry %d", chain.get(i).seq(), chain.get(i - 1).seq())
          .isTrue();
      assertThat(chain.get(i).hash()).isEqualTo(expectedHash(shop.tenant(), chain.get(i)));
    }
  }

  @Test
  void outsideAShopNothingIsWritten() {
    assertThatThrownBy(() -> audit.record(AuditEntry.of("role.created", "role", null)))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void theApplicationCanNeitherChangeNorRemoveAnEntry() {
    recordCommitted(shop.tenant(), nimal, AuditEntry.of("role.created", "role", null));

    assertThatThrownBy(() ->
            asApp(shop.tenant(), db -> db.sql("update audit_log set reason = 'edited'").update()))
        .rootCause()
        .hasMessageContaining("permission denied");
    assertThatThrownBy(() -> asApp(shop.tenant(), db -> db.sql("delete from audit_log").update()))
        .rootCause()
        .hasMessageContaining("permission denied");
  }
}
