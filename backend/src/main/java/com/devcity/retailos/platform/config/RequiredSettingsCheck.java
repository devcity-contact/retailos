package com.devcity.retailos.platform.config;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Stops the application before anything starts when a setting that must come from an environment
 * variable is missing, and names every missing variable at once. Without it a missing DB_PASSWORD
 * would show up later as a confusing database login error.
 *
 * <p>Registered in {@code META-INF/spring.factories}, so it runs for the application and for tests.
 */
public class RequiredSettingsCheck
    implements ApplicationContextInitializer<ConfigurableApplicationContext> {

  /**
   * Settings that staging and prod read from environment variables. Absent keys are left to Spring.
   */
  static final List<String> REQUIRED =
      List.of(
          "spring.datasource.url",
          "spring.datasource.username",
          "spring.datasource.password",
          "retailos.web.allowed-origins",
          // The key that signs access tokens (AUTN-03).
          "retailos.security.token-signing.current-key",
          // The key that encrypts two-step secrets (AUTN-08).
          "retailos.security.two-step.encryption-key",
          // The mail server and sender: required in prod, optional in staging (AUTN-13). The
          // password is a secret, so it has no default anywhere: set it empty where there is none.
          "retailos.mail.smtp.host",
          "retailos.mail.smtp.password",
          "retailos.mail.from",
          // File storage (CATL-07): the bucket and its keys; the endpoint on staging (its own
          // SeaweedFS), the region in production. The secret key has no default anywhere.
          "retailos.storage.bucket",
          "retailos.storage.endpoint",
          "retailos.storage.region",
          "retailos.storage.access-key",
          "retailos.storage.secret-key",
          // The migration step (profile migrate, DEPL-03).
          "retailos.database.app-user",
          "retailos.database.app-password");

  private static final Pattern PLACEHOLDER =
      Pattern.compile("Could not resolve placeholder '([^':]+)'");

  @Override
  public void initialize(ConfigurableApplicationContext context) {
    List<String> missing = missingVariables(context.getEnvironment());
    if (!missing.isEmpty()) {
      throw new IllegalStateException(
          "Missing environment variables: "
              + String.join(", ", missing)
              + ". Set them on the host (secret store or .env file); they are never written into"
              + " the application*.yml files.");
    }
  }

  static List<String> missingVariables(ConfigurableEnvironment environment) {
    List<String> missing = new ArrayList<>();
    for (String key : REQUIRED) {
      try {
        environment.getProperty(key);
      } catch (IllegalArgumentException unresolved) {
        Matcher name = PLACEHOLDER.matcher(String.valueOf(unresolved.getMessage()));
        missing.add(name.find() ? name.group(1) : key);
      }
    }
    return missing;
  }
}
