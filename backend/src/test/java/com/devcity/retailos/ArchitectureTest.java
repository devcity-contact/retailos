package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * SET-06: every architecture rule holds for the production code. Run alone with ./gradlew
 * modulithVerify.
 */
class ArchitectureTest {

  static final String ROOT = "com.devcity.retailos";

  static final JavaClasses production =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages(ROOT);

  static Stream<String> rules() {
    return ArchitectureRules.names();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void holds(String rule) {
    ArchitectureRules.all(ROOT).get(rule).check(production);
  }

  @Test
  void checksTheRealProductionCode() {
    // Every rule allows an empty code base, so make sure the import really found the application.
    assertThat(production.contain(RetailOsApplication.class)).isTrue();
    assertThat(
            production.stream()
                .noneMatch(type -> type.getPackageName().startsWith("com.devcity.archfixture")))
        .isTrue();
  }
}
