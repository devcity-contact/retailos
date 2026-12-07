package com.devcity.retailos.platform.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a {@code PUT} or {@code PATCH} that needs no {@code If-Match} (CORE-07), because it doesn't
 * change a versioned resource that two people could edit at once, e.g. {@code PUT
 * /api/v1/me/password}. The architecture rule {@code updates-need-if-match} accepts it only with a
 * reason.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface NotVersioned {

  /** Why this update can't lose someone else's change. */
  String value();
}
