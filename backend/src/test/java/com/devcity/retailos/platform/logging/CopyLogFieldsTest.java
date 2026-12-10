package com.devcity.retailos.platform.logging;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.web.LogFields;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

/**
 * CORE-12: a background task, such as an event listener, logs with the fields of the code that
 * started it, and the thread it runs on gets its own fields back afterwards.
 */
class CopyLogFieldsTest {

  final CopyLogFields decorator = new CopyLogFields();

  @AfterEach
  void clear() {
    MDC.clear();
  }

  @Test
  void theTaskSeesTheFieldsOfTheCodeThatStartedIt() throws Exception {
    MDC.put(LogFields.REQUEST_ID, "req-1");
    AtomicReference<String> seen = new AtomicReference<>();
    Runnable task = decorator.decorate(() -> seen.set(MDC.get(LogFields.REQUEST_ID)));
    MDC.clear();

    Thread thread = Thread.ofVirtual().start(task);
    thread.join();

    assertThat(seen).hasValue("req-1");
  }

  @Test
  void theThreadGetsItsOwnFieldsBack() {
    MDC.put(LogFields.REQUEST_ID, "req-1");
    Runnable task = decorator.decorate(() -> MDC.put(LogFields.SALE_ID, "sale-1"));
    MDC.clear();
    MDC.put(LogFields.REQUEST_ID, "req-2");

    task.run();

    assertThat(MDC.get(LogFields.REQUEST_ID)).isEqualTo("req-2");
    assertThat(MDC.get(LogFields.SALE_ID)).isNull();
  }

  @Test
  void aTaskStartedWithoutFieldsRunsWithout() {
    Runnable task = decorator.decorate(() -> assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty());
    MDC.put(LogFields.REQUEST_ID, "req-2");

    task.run();

    assertThat(MDC.get(LogFields.REQUEST_ID)).isEqualTo("req-2");
  }
}
