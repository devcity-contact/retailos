package com.devcity.retailos.platform.database;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How the application treats the database migrations (DB-01, DEPL-03), under {@code
 * retailos.database} in the application*.yml files.
 *
 * @param migrations {@code apply} (local and test: migrate on start), {@code validate} (staging and
 *     prod: refuse to start unless the migration step already ran) or {@code apply-and-exit} (the
 *     migration step itself, profile {@code migrate})
 */
@ConfigurationProperties("retailos.database")
public record DatabaseProperties(@DefaultValue("apply") Migrations migrations) {

  /** What happens to the migrations when the application starts. */
  public enum Migrations {
    /** Apply the missing ones, then run as usual. For your own computer and the tests. */
    APPLY,
    /** Only check that every one is applied and none changed; stop the start-up if not. */
    VALIDATE,
    /** Apply them as the owner, give the application's role its login, and exit. */
    APPLY_AND_EXIT
  }
}
