package com.devcity.retailos.platform.logging;

import java.util.Map;
import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

/**
 * Hands the log fields of the code that starts a background task (CORE-08) to the task, so a
 * listener's log lines carry the request id and trace id of the request that published the event
 * (CORE-12). The thread's own fields are put back afterwards. Spring Boot applies it to the
 * executor behind {@code @Async} and {@code @ApplicationModuleListener}.
 */
final class CopyLogFields implements TaskDecorator {

  @Override
  public Runnable decorate(Runnable task) {
    Map<String, String> fields = MDC.getCopyOfContextMap();
    return () -> {
      Map<String, String> previous = MDC.getCopyOfContextMap();
      set(fields);
      try {
        task.run();
      } finally {
        set(previous);
      }
    };
  }

  private static void set(Map<String, String> fields) {
    if (fields == null) {
      MDC.clear();
    } else {
      MDC.setContextMap(fields);
    }
  }
}
