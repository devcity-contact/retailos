package com.devcity.retailos.tenancy.internal.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.tenancy.PlanFeature;
import com.devcity.retailos.tenancy.PlanLimit;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The plan catalog matches ../Doc/plans.html#compare (BIZ-06). */
class PlanTest {

  @Test
  void limitsAreThoseOfThePlansPage() {
    assertThat(limits(Plan.LITE)).containsExactly(1, 1, 2, 2_000);
    assertThat(limits(Plan.STARTER)).containsExactly(1, 2, 5, null);
    assertThat(limits(Plan.BUSINESS)).containsExactly(5, 3, 25, null);
    assertThat(limits(Plan.ENTERPRISE)).containsExactly(null, null, null, null);
  }

  @Test
  void industryModulesAreAnAddOnExceptOnLiteAndIncludedInEnterprise() {
    assertThat(Plan.LITE.modules()).isEqualTo(Plan.Modules.NONE);
    assertThat(Plan.STARTER.modules()).isEqualTo(Plan.Modules.ADD_ON);
    assertThat(Plan.BUSINESS.modules()).isEqualTo(Plan.Modules.ADD_ON);
    assertThat(Plan.ENTERPRISE.modules()).isEqualTo(Plan.Modules.INCLUDED);
  }

  @Test
  void customRolesAndTheAuditViewerStartAtBusiness() {
    assertThat(Plan.LITE.features()).isEmpty();
    assertThat(Plan.STARTER.includes(PlanFeature.BATCHES)).isTrue();
    assertThat(Plan.STARTER.includes(PlanFeature.WINDOWS_REGISTER)).isTrue();
    assertThat(Plan.STARTER.includes(PlanFeature.CUSTOM_ROLES)).isFalse();
    assertThat(Plan.STARTER.includes(PlanFeature.AUDIT_VIEWER)).isFalse();
    assertThat(Plan.BUSINESS.features()).containsExactlyInAnyOrder(PlanFeature.values());
    assertThat(Plan.ENTERPRISE.features()).containsExactlyInAnyOrder(PlanFeature.values());
  }

  @Test
  void aShopOnTrialHasBusinesssPlanWhateverItPicked() {
    assertThat(new PlanState("LITE", "TRIAL", null, 0).effective()).isEqualTo(Plan.BUSINESS);
    assertThat(new PlanState("ENTERPRISE", "TRIAL", null, 0).effective()).isEqualTo(Plan.BUSINESS);
    assertThat(new PlanState("LITE", "ACTIVE", null, 0).effective()).isEqualTo(Plan.LITE);
    assertThat(new PlanState("STARTER", "GRACE", null, 0).effective()).isEqualTo(Plan.STARTER);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "_si", "_ta"})
  void plan001sDetailSaysWhichLimitInEveryLanguage(String language) throws Exception {
    Properties messages = new Properties();
    try (InputStream in =
        getClass().getResourceAsStream("/i18n/messages" + language + ".properties")) {
      messages.load(new InputStreamReader(in, StandardCharsets.UTF_8));
    }
    MessageFormat detail =
        new MessageFormat(messages.getProperty("error.PLAN-001.detail"), Locale.ENGLISH);

    for (int which = 0; which <= PlanLimit.values().length + 4; which++) {
      String text = detail.format(new Object[] {which, 2_000});
      assertThat(text).doesNotContain("{").doesNotContain("|");
      if (which < PlanLimit.values().length) {
        assertThat(text).contains("2,000");
      }
    }
    assertThat(detail.format(new Object[] {0, 1})).isNotEqualTo(detail.format(new Object[] {2, 1}));
  }

  private static java.util.List<Integer> limits(Plan plan) {
    java.util.List<Integer> limits = new java.util.ArrayList<>();
    for (PlanLimit limit : PlanLimit.values()) {
      limits.add(plan.allows(limit));
    }
    return limits;
  }
}
