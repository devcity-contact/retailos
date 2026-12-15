package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Proves every rule in {@link ArchitectureRules} fails on a deliberately bad class in {@code
 * com.devcity.archfixture}, which lives outside the real modules.
 */
class ArchitectureGuardTest {

  static final String ROOT = "com.devcity.archfixture";

  static final JavaClasses fixture = new ClassFileImporter().importPackages(ROOT);

  /** Rule -> the bad class or member its failure message must name. */
  static final Map<String, String> EXPECTED =
      Map.ofEntries(
          Map.entry("no-floating-point", "PriceLine.price"),
          Map.entry("no-system-clock", "ShiftService"),
          Map.entry("no-other-module-internals", "inventory.internal.service.StockService"),
          Map.entry("other-modules-only-from-services", "CatalogLookupController"),
          Map.entry("web-skips-no-layer", "SaleController"),
          Map.entry("service-has-no-http", "RefundService"),
          Map.entry("repository-calls-no-upper-layer", "HeldBillRepository"),
          Map.entry("model-calls-no-layer", "SaleLine"),
          Map.entry("controllers-in-web", "PriceEndpoint"),
          Map.entry("updates-need-if-match", "HoldController.rename"),
          Map.entry("endpoints-declare-access", "HoldController.note"),
          Map.entry("known-permissions", "HoldController.printed"),
          Map.entry("services-in-service", "TotalsService"),
          Map.entry("repositories-in-repository", "SaleStore"),
          Map.entry("module-api-is-interface", "SalesApi"),
          Map.entry("events-are-records", "SaleCompleted"),
          Map.entry("events-are-domain-events", "SaleReturned"),
          Map.entry("listeners-are-module-listeners", "VisitStatsListener.onVoided"),
          Map.entry("module-listeners-have-an-id", "VisitStatsListener.countVoided"),
          Map.entry("scheduled-jobs-are-locked", "VisitStatsListener.recountNightly"),
          Map.entry("cache-keys-carry-the-shop", "PriceCache.priceOf"),
          Map.entry("no-field-injection", "ReceiptService.repository"),
          Map.entry("no-setter-injection", "ReceiptService.setPrinter"));

  /** Rules whose bad example needs a library that isn't on the classpath yet. */
  static final Map<String, String> NOT_YET_PROVABLE =
      Map.of(
          "entities-in-model",
          "needs jakarta.persistence; add a bad example with the JPA set-up (DB-12)");

  static Stream<String> provable() {
    return ArchitectureRules.names().filter(rule -> !NOT_YET_PROVABLE.containsKey(rule));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("provable")
  void failsOnItsBadExample(String rule) {
    assertThatThrownBy(() -> ArchitectureRules.all(ROOT).get(rule).check(fixture))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining(EXPECTED.get(rule));
  }

  @Test
  void everyRuleHasABadExampleOrAReason() {
    assertThat(ArchitectureRules.names())
        .allMatch(rule -> EXPECTED.containsKey(rule) || NOT_YET_PROVABLE.containsKey(rule));
  }
}
