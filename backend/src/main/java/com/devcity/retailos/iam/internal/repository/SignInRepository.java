package com.devcity.retailos.iam.internal.repository;

import com.devcity.retailos.iam.internal.model.SignInAccount;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * What signing in reads and writes (AUTN-07). {@link #account} finds the account before any shop is
 * known, through the {@code sign_in_account} function (V7), which reads as the schema's owner.
 * Every other query runs in a transaction set to the account's shop, names that shop as well as
 * relying on row-level security (TNT-02), and so sees nothing of another shop's.
 */
@Repository
public class SignInRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public SignInRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The active account with this e-mail, compared without case; empty when there is none. */
  public Optional<SignInAccount> account(String email) {
    return jdbc.sql(
            "select tenant_id, user_id, password_hash, mfa_enabled from sign_in_account(:email)")
        .param("email", email)
        .query((row, n) ->
            new SignInAccount(
                row.getObject("tenant_id", UUID.class),
                row.getObject("user_id", UUID.class),
                row.getString("password_hash"),
                row.getBoolean("mfa_enabled")))
        .optional();
  }

  /** The person's name, e-mail, roles, token version and branches, in the current shop. */
  public Optional<SignedInProfile> profile(UUID userId) {
    record Person(String fullName, String email, int tokenVersion) {}
    Optional<Person> person =
        jdbc.sql(
                "select full_name, email, token_version from app_user where tenant_id = "
                    + CURRENT_SHOP
                    + " and id = :user and active and archived_at is null")
            .param("user", userId)
            .query((row, n) ->
                new Person(
                    row.getString("full_name"),
                    row.getString("email"),
                    row.getInt("token_version")))
            .optional();
    if (person.isEmpty()) {
      return Optional.empty();
    }
    List<UUID> roles =
        jdbc.sql(
                """
                select distinct ur.role_id
                  from user_role ur
                  join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
                 where ur.tenant_id = %s and ur.user_id = :user and r.archived_at is null
                 order by ur.role_id
                """
                    .formatted(CURRENT_SHOP))
            .param("user", userId)
            .query(UUID.class)
            .list();
    List<SignedInProfile.Branch> branches =
        jdbc.sql(
                """
                select b.id, b.code, b.name
                  from branch b
                 where b.tenant_id = %s
                   and b.archived_at is null
                   and exists (select from user_role ur
                                 join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
                                where ur.tenant_id = b.tenant_id
                                  and ur.user_id = :user
                                  and r.archived_at is null
                                  and (ur.branch_id is null or ur.branch_id = b.id))
                 order by b.code
                """
                    .formatted(CURRENT_SHOP))
            .param("user", userId)
            .query((row, n) ->
                new SignedInProfile.Branch(
                    row.getObject("id", UUID.class), row.getString("code"), row.getString("name")))
            .list();
    Person p = person.get();
    return Optional.of(
        new SignedInProfile(
            userId,
            jdbc.sql("select " + CURRENT_SHOP).query(UUID.class).single(),
            p.fullName(),
            p.email(),
            roles,
            p.tokenVersion(),
            branches));
  }

  /** Whether the person is a new shop's owner who hasn't confirmed their e-mail yet (BIZ-01). */
  public boolean emailUnverified(UUID userId) {
    return jdbc.sql(
            "select email_unverified from app_user where tenant_id = "
                + CURRENT_SHOP
                + " and id = :user")
        .param("user", userId)
        .query(Boolean.class)
        .optional()
        .orElse(false);
  }

  /**
   * Records that the person has proved they read their e-mail (BIZ-01).
   *
   * @return whether they hadn't before, in the current shop
   */
  public boolean confirmEmail(UUID userId) {
    return jdbc.sql(
                "update app_user set email_unverified = false where tenant_id = "
                    + CURRENT_SHOP
                    + " and id = :user and email_unverified")
            .param("user", userId)
            .update()
        == 1;
  }

  /** Stores a new hash of the person's password, made with today's settings (AUTN-01). */
  public void replacePasswordHash(UUID userId, String hash) {
    jdbc.sql(
            "update app_user set password_hash = :hash where tenant_id = "
                + CURRENT_SHOP
                + " and id = :user")
        .param("hash", hash)
        .param("user", userId)
        .update();
  }

  /**
   * The hash of the active person's password, in the current shop; empty without one (PIN only).
   */
  public Optional<String> passwordHash(UUID userId) {
    return jdbc.sql(
            "select password_hash from app_user where tenant_id = "
                + CURRENT_SHOP
                + " and id = :user and active and archived_at is null and password_hash is not"
                + " null")
        .param("user", userId)
        .query(String.class)
        .optional();
  }

  /** The language the person chose (en, si or ta), in the current shop; empty until they choose. */
  public Optional<String> language(UUID userId) {
    return jdbc.sql(
            "select language from app_user where tenant_id = "
                + CURRENT_SHOP
                + " and id = :user and language is not null")
        .param("user", userId)
        .query(String.class)
        .optional();
  }

  /** Keeps the language the person chose (ADMA-11). */
  public void setLanguage(UUID userId, String language) {
    jdbc.sql(
            "update app_user set language = :language where tenant_id = "
                + CURRENT_SHOP
                + " and id = :user")
        .param("language", language)
        .param("user", userId)
        .update();
  }
}
