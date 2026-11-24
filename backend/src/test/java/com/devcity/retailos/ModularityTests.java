package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * SET-05: the module boundary check (INV-08). Fails the build when a module uses another module's
 * {@code internal} package or the modules depend on each other in a circle. Run alone with
 * {@code ./gradlew modulithVerify}.
 */
class ModularityTests {

    static final ApplicationModules modules = ApplicationModules.of(RetailOsApplication.class);

    @Test
    void modulesOnlyUseEachOthersPublicParts() {
        modules.verify();
    }

    @Test
    void platformDependsOnNoBusinessModule() {
        var platform = modules.getModuleByName("platform").orElseThrow();

        assertThat(platform.getDirectDependencies(modules).uniqueModules())
                .as("platform is the shared kernel: extensions -> core -> platform, never back")
                .isEmpty();
    }

    @Test
    void writesTheModuleDocumentation() {
        // Module diagrams (PlantUML / C4) and one canvas per module, in build/spring-modulith-docs.
        new Documenter(modules).writeDocumentation();
    }
}
