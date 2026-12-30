package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.config.EnvironmentName;
import com.devcity.retailos.platform.config.RequiredSettingsCheck;
import com.devcity.retailos.platform.config.RetailOsProperties;
import java.net.URI;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;

/**
 * SET-07: the four profiles load, settings are checked at start-up, and secrets come only from the
 * environment.
 */
class ConfigProfilesTest {

  /** Stand-ins for the environment variables a staging or production host sets. */
  static final String[] HOST_VARIABLES = {
    "DB_URL=jdbc:postgresql://db:5432/retailos",
    "DB_USER=retailos_app",
    "DB_PASSWORD=from-the-secret-store",
    "ADMIN_ORIGIN=https://admin.example.lk",
    "JWT_SIGNING_KEY=from-the-secret-store",
    "MFA_ENCRYPTION_KEY=from-the-secret-store",
    "MAIL_HOST=smtp.example.lk",
    "MAIL_PASSWORD=from-the-secret-store",
    "MAIL_FROM=RetailOS <no-reply@example.lk>",
    "S3_BUCKET=retailos",
    "S3_ENDPOINT=http://s3:8333",
    "S3_REGION=auto",
    "S3_ACCESS_KEY=retailos",
    "S3_SECRET_KEY=from-the-secret-store"
  };

  @EnableConfigurationProperties(RetailOsProperties.class)
  static class Settings {}

  static ApplicationContextRunner withProfile(String profile) {
    return new ApplicationContextRunner()
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withInitializer(new RequiredSettingsCheck())
        .withConfiguration(
            AutoConfigurations.of(
                ConfigurationPropertiesAutoConfiguration.class, ValidationAutoConfiguration.class))
        .withUserConfiguration(Settings.class)
        .withSystemProperties("spring.profiles.active=" + profile);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"local, LOCAL", "test, TEST"})
  void localAndTestNeedNoEnvironmentVariables(String profile, EnvironmentName expected) {
    withProfile(profile)
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context.getBean(RetailOsProperties.class).environment()).isEqualTo(expected);
        });
  }

  /** DB-01: Flyway's clean wipes a database; only a developer's own local one may be wiped. */
  @ParameterizedTest(name = "{0}")
  @CsvSource({"local, false", "test, true", "staging, true", "prod, true"})
  void onlyTheLocalProfileMayCleanTheDatabase(String profile, boolean cleanDisabled) {
    withProfile(profile)
        .withSystemProperties(HOST_VARIABLES)
        .run(context ->
            assertThat(
                    context
                        .getEnvironment()
                        .getProperty("spring.flyway.clean-disabled", Boolean.class))
                .isEqualTo(cleanDisabled));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"staging, STAGING", "prod, PROD"})
  void stagingAndProdStartWhenTheHostSetsTheVariables(String profile, EnvironmentName expected) {
    withProfile(profile)
        .withSystemProperties(HOST_VARIABLES)
        .run(context -> {
          assertThat(context).hasNotFailed();
          RetailOsProperties settings = context.getBean(RetailOsProperties.class);
          assertThat(settings.environment()).isEqualTo(expected);
          assertThat(settings.environment().isShared()).isTrue();
          assertThat(settings.web().allowedOrigins())
              .containsExactly(URI.create("https://admin.example.lk"));
          assertThat(context.getEnvironment().getProperty("spring.datasource.password"))
              .isEqualTo("from-the-secret-store");
        });
  }

  /** DEPL-03: the migration step needs the owner's login as well as the application's. */
  @ParameterizedTest(name = "{0},migrate")
  @CsvSource({"staging", "prod"})
  void theMigrationStepNamesTheOwnersLoginWhenMissing(String profile) {
    withProfile(profile + ",migrate")
        .withSystemProperties(HOST_VARIABLES)
        .run(context ->
            assertThat(context)
                .hasFailed()
                .getFailure()
                .hasMessageContaining(
                    "Missing environment variables: DB_MIGRATION_USER, DB_MIGRATION_PASSWORD"));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"staging", "prod"})
  void stagingAndProdOnlyValidateTheMigrations(String profile) {
    withProfile(profile)
        .withSystemProperties(HOST_VARIABLES)
        .run(context ->
            assertThat(context.getEnvironment().getProperty("retailos.database.migrations"))
                .isEqualTo("validate"));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        // Staging may run without a mail server (AUTN-13); production may not.
        // Staging has its own storage, with a default region; production names its region
        // (CATL-07).
        "staging | DB_URL, DB_USER, DB_PASSWORD, ADMIN_ORIGIN, JWT_SIGNING_KEY, MFA_ENCRYPTION_KEY,"
            + " MAIL_PASSWORD, S3_BUCKET, S3_ENDPOINT, S3_ACCESS_KEY, S3_SECRET_KEY.",
        "prod    | DB_URL, DB_USER, DB_PASSWORD, ADMIN_ORIGIN, JWT_SIGNING_KEY, MFA_ENCRYPTION_KEY,"
            + " MAIL_HOST, MAIL_PASSWORD, MAIL_FROM, S3_BUCKET, S3_REGION, S3_ACCESS_KEY,"
            + " S3_SECRET_KEY."
      })
  void stagingAndProdRefuseToStartWithoutTheVariablesAndNameThem(String profile, String missing) {
    withProfile(profile)
        .run(context ->
            assertThat(context)
                .hasFailed()
                .getFailure()
                .hasMessageContaining("Missing environment variables: " + missing));
  }

  @Test
  void refusesToStartWithoutAnEnvironmentProfile() {
    withProfile("")
        .run(context ->
            assertThat(context)
                .hasFailed()
                .getFailure()
                .rootCause()
                .hasMessageContaining("choose an environment profile"));
  }

  @Test
  void businessDatesFollowSriLankaTime() {
    withProfile("local")
        .run(context ->
            assertThat(context.getBean(RetailOsProperties.class).timeZone())
                .isEqualTo(ZoneId.of("Asia/Colombo")));
  }

  @Test
  void rejectsAnUnknownTimeZone() {
    withProfile("local")
        .withPropertyValues("retailos.time-zone=Mars/Olympus")
        .run(context -> assertThat(context).hasFailed());
  }

  @Test
  void localUsesTheDockerComposeDatabaseUnlessOverridden() {
    withProfile("local")
        .run(context -> {
          assertThat(context.getEnvironment().getProperty("spring.datasource.url"))
              .isEqualTo("jdbc:postgresql://localhost:5432/retailos");
        });
    withProfile("local")
        .withSystemProperties("DB_URL=jdbc:postgresql://elsewhere:5432/retailos")
        .run(context ->
            assertThat(context.getEnvironment().getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://elsewhere:5432/retailos"));
  }
}
