package com.devcity.retailos.platform.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.id.Ids;
import com.devcity.retailos.platform.web.LogFields;
import com.devcity.retailos.platform.web.RequestContext;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * TNT-03: a listener runs as the shop of the event it handles, whatever thread it is on, keeping
 * the publisher's request id when the thread has it; the thread's own context comes back
 * afterwards.
 */
class ListenerContextTest {

  record StockCounted(UUID eventId, Instant occurredAt, UUID tenantId) implements DomainEvent {}

  /** What the listener saw: the context while it ran. */
  public static class Listener {

    RequestContext seen;
    String requestId;

    @ApplicationModuleListener(id = "test.stock-counted")
    public void on(StockCounted event) {
      seen = RequestContext.current().orElse(null);
      requestId = MDC.get(LogFields.REQUEST_ID);
    }

    @ApplicationModuleListener(id = "test.no-event")
    public void on(String notAnEvent) {
      seen = RequestContext.current().orElse(null);
    }
  }

  final Listener target = new Listener();
  final Listener listener = proxied(target);

  static Listener proxied(Listener target) {
    ProxyFactory factory = new ProxyFactory(target);
    factory.setProxyTargetClass(true);
    factory.addAdvisor(ListenerContext.listenerContextAdvisor());
    return (Listener) factory.getProxy();
  }

  @AfterEach
  void clearLogFields() {
    MDC.clear();
  }

  @Test
  void theListenerRunsAsTheEventsShop() {
    UUID shop = Ids.newId();

    listener.on(new StockCounted(Ids.newId(), Instant.now(), shop));

    assertThat(target.seen.tenantId()).isEqualTo(shop);
    assertThat(target.seen.userId()).isNull();
    assertThat(target.seen.requestId()).isNotBlank();
    assertThat(RequestContext.current()).isEmpty();
  }

  @Test
  void itKeepsThePublishersRequestIdFromTheLogFields() {
    MDC.put(LogFields.REQUEST_ID, "req-tnt-03");

    listener.on(new StockCounted(Ids.newId(), Instant.now(), Ids.newId()));

    assertThat(target.seen.requestId()).isEqualTo("req-tnt-03");
    assertThat(target.requestId).isEqualTo("req-tnt-03");
    assertThat(MDC.get(LogFields.TENANT_ID)).isNull();
  }

  @Test
  void anEventAboutNoShopRunsWithNoShop() {
    listener.on(new StockCounted(Ids.newId(), Instant.now(), null));

    assertThat(target.seen.tenantId()).isNull();
  }

  @Test
  void aMethodWithoutADomainEventIsLeftAlone() {
    listener.on("hello");

    assertThat(target.seen).isNull();
  }
}
