package com.devcity.retailos.platform.id;

import java.util.UUID;

/**
 * New ids for rows the server creates (CORE-01): UUIDv7, time-ordered. {@code Ids.newId()} from any
 * module; tests that need fixed times make their own {@link UuidV7Generator} with a fixed clock.
 */
public final class Ids {

  private static final UuidV7Generator GENERATOR = new UuidV7Generator();

  private Ids() {}

  public static UUID newId() {
    return GENERATOR.next();
  }
}
