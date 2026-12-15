package com.devcity.retailos.iam.internal.repository;

import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.model.TwoStepState;
import java.sql.Array;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Two-step sign-in's columns of {@code app_user} (AUTN-08, V8), for a person of the current shop.
 * Each query names the shop the transaction is set to as well as relying on row-level security
 * (TNT-02), and the writes that must happen once are conditional, so two requests at the same time
 * can't both use one code.
 */
@Repository
public class TwoStepRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private static final String PERSON =
      " where tenant_id = " + CURRENT_SHOP + " and id = :user and active and archived_at is null";

  private final JdbcClient jdbc;

  public TwoStepRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The person's two-step state; empty for someone not of the current shop, or turned off. */
  public Optional<TwoStepState> state(UUID userId) {
    return jdbc.sql(
            "select email, mfa_enabled, mfa_secret, mfa_last_step, mfa_recovery_codes from app_user"
                + PERSON)
        .param("user", userId)
        .query((row, n) ->
            new TwoStepState(
                userId,
                row.getString("email"),
                row.getBoolean("mfa_enabled"),
                row.getBytes("mfa_secret"),
                row.getObject("mfa_last_step", Long.class),
                strings(row.getArray("mfa_recovery_codes"))))
        .optional();
  }

  /**
   * Whether any of the person's roles grants {@code tenant.settings}: two-step is then required.
   */
  public boolean requiresTwoStep(UUID userId) {
    return jdbc.sql(
            """
            select exists (select from user_role ur
                             join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
                             join role_permission rp on rp.tenant_id = ur.tenant_id
                                                    and rp.role_id = ur.role_id
                            where ur.tenant_id = %s
                              and ur.user_id = :user
                              and r.archived_at is null
                              and rp.permission = :permission)
            """
                .formatted(CURRENT_SHOP))
        .param("permission", Permission.TENANT_SETTINGS.key())
        .param("user", userId)
        .query(Boolean.class)
        .single();
  }

  /** Stores a new secret while two-step sign-in is off; false if it's on (or no such person). */
  public boolean startSetup(UUID userId, byte[] encryptedSecret) {
    return jdbc.sql(
                "update app_user set mfa_secret = :secret, mfa_last_step = null"
                    + PERSON
                    + " and not mfa_enabled")
            .param("secret", encryptedSecret)
            .param("user", userId)
            .update()
        == 1;
  }

  /** Turns two-step sign-in on with the step just used and the recovery codes' hashes. */
  public boolean turnOn(UUID userId, long step, List<String> recoveryCodeHashes) {
    return jdbc.sql(
                "update app_user set mfa_enabled = true, mfa_last_step = :step,"
                    + " mfa_recovery_codes = :codes"
                    + PERSON
                    + " and not mfa_enabled and mfa_secret is not null")
            .param("step", step)
            .param("codes", recoveryCodeHashes.toArray(String[]::new))
            .param("user", userId)
            .update()
        == 1;
  }

  /** Records that a code for this step was used; false if a code for it or a later one was. */
  public boolean useStep(UUID userId, long step) {
    return jdbc.sql(
                "update app_user set mfa_last_step = :step"
                    + PERSON
                    + " and (mfa_last_step is null or mfa_last_step < :step)")
            .param("step", step)
            .param("user", userId)
            .update()
        == 1;
  }

  /** Uses up a recovery code by its hash; false if the person has no such unused code. */
  public boolean useRecoveryCode(UUID userId, String hash) {
    return jdbc.sql(
                "update app_user set mfa_recovery_codes = array_remove(mfa_recovery_codes, :hash)"
                    + PERSON
                    + " and :hash = any(mfa_recovery_codes)")
            .param("hash", hash)
            .param("user", userId)
            .update()
        == 1;
  }

  private static List<String> strings(Array array) throws SQLException {
    return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
  }
}
