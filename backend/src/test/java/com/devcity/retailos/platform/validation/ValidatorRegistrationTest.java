package com.devcity.retailos.platform.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.validation.ConstraintValidator;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * CORE-05: Hibernate Validator finds our validators only through {@code
 * META-INF/services/jakarta.validation.ConstraintValidator}, so every one must be listed there.
 */
class ValidatorRegistrationTest {

  @Test
  void everyValidatorIsListedAndEveryListedClassExists() throws IOException {
    List<String> validators =
        new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.devcity.retailos")
                .stream()
                .filter(type -> type.isAssignableTo(ConstraintValidator.class))
                .filter(type -> !type.getModifiers().contains(JavaModifier.ABSTRACT))
                .map(JavaClass::getName)
                .sorted()
                .toList();

    List<String> listed;
    try (InputStream in =
        getClass()
            .getResourceAsStream("/META-INF/services/jakarta.validation.ConstraintValidator")) {
      listed =
          new String(in.readAllBytes(), StandardCharsets.UTF_8)
              .lines()
              .map(String::strip)
              .filter(line -> !line.isEmpty() && !line.startsWith("#"))
              .sorted()
              .toList();
    }

    assertThat(validators).hasSize(16);
    assertThat(listed).isEqualTo(validators);
  }
}
