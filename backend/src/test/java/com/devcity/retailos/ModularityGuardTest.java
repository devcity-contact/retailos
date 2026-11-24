package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.Violations;

/**
 * Proves the boundary check in {@link ModularityTests} really fails on a forbidden dependency.
 * The fixture lives outside {@code com.devcity.retailos}, so it never touches the real modules.
 */
class ModularityGuardTest {

    @Test
    void failsWhenAModuleUsesAnotherModulesInternalPackage() {
        // The fixture is compiled with the tests, which ApplicationModules skips by default.
        ImportOption includeTestClasses = location -> true;
        var fixture = ApplicationModules.of("com.devcity.modulithfixture", includeTestClasses);

        assertThatThrownBy(fixture::verify)
                .isInstanceOf(Violations.class)
                .hasMessageContaining("OrderService")
                .hasMessageContaining("internal.StockRepository");
    }
}
