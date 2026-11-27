package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.NamedInterface;

/**
 * SET-04: the 15 business modules plus the platform shared kernel exist, each laid out the same way
 * (ADR-015).
 */
class ModuleLayoutTest {

  static final List<String> BUSINESS_MODULES =
      List.of(
          "tenancy",
          "iam",
          "devices",
          "audit",
          "catalog",
          "pricing",
          "tax",
          "inventory",
          "purchasing",
          "sales",
          "payments",
          "cash",
          "customers",
          "sync",
          "reporting");

  static final ApplicationModules modules = ApplicationModules.of(RetailOsApplication.class);

  static final Path SOURCES = Path.of("src/main/java/com/devcity/retailos");

  static Stream<String> businessModules() {
    return BUSINESS_MODULES.stream();
  }

  @Test
  void modulithFindsTheFifteenModulesAndPlatform() {
    Stream<String> found = modules.stream().map(module -> module.getIdentifier().toString());

    assertThat(found)
        .containsExactlyInAnyOrderElementsOf(
            Stream.concat(BUSINESS_MODULES.stream(), Stream.of("platform")).toList());
  }

  @Test
  void platformIsOpenToEveryModule() {
    assertThat(module("platform").isOpen()).isTrue();
  }

  @Test
  void eventsAndSpiArePublicNamedInterfaces() {
    assertThat(namedInterfaces("sales")).contains("events", "spi");
    assertThat(namedInterfaces("pricing")).contains("spi");
    assertThat(namedInterfaces("inventory")).contains("events");
  }

  @ParameterizedTest
  @MethodSource("businessModules")
  void everyModuleHasTheFourInternalLayers(String module) {
    for (String layer : List.of("web", "service", "repository", "model")) {
      assertThat(
              SOURCES
                  .resolve(module)
                  .resolve("internal")
                  .resolve(layer)
                  .resolve("package-info.java"))
          .as("%s/internal/%s", module, layer)
          .satisfies(path -> assertThat(Files.isRegularFile(path)).isTrue());
    }
  }

  private static ApplicationModule module(String name) {
    return modules.getModuleByName(name).orElseThrow();
  }

  private static Stream<String> namedInterfaces(String name) {
    return module(name).getNamedInterfaces().stream().map(NamedInterface::getName);
  }
}
