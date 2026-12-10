package com.devcity.retailos.platform.event;

import com.devcity.retailos.platform.json.JsonSettings;
import org.springframework.modulith.events.core.EventSerializer;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes stored events as JSON with the API's rules (CORE-02): money and quantities are strings,
 * never numbers (INV-03), and times are ISO-8601 UTC. Reading back is lenient about one thing the
 * API is strict about: a field the code doesn't know is ignored, so an event stored by a newer
 * release can still be handled after a rollback (INV-13).
 */
final class JsonEventSerializer implements EventSerializer {

  private final JsonMapper mapper;

  JsonEventSerializer() {
    this.mapper =
        JsonSettings.configure(JsonMapper.builder())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
  }

  @Override
  public Object serialize(Object event) {
    return mapper.writeValueAsString(event);
  }

  @Override
  public <T> T deserialize(Object serialized, Class<T> type) {
    return mapper.readValue(serialized.toString(), type);
  }
}
