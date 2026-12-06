package com.devcity.retailos.platform.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * CORE-04: every error code in the production code is well formed, used once, and has its title in
 * the message bundles (MessageBundlesTest then checks Sinhala and Tamil have it too). CORE-05: so
 * does every field error code.
 */
class ErrorCatalogTest {

  static List<ErrorCode> allCodes() {
    return new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.devcity.retailos")
            .stream()
            .filter(JavaClass::isEnum)
            .filter(type -> type.isAssignableTo(ErrorCode.class))
            .map(JavaClass::reflect)
            .flatMap(type -> Arrays.stream(type.getEnumConstants()))
            .map(ErrorCode.class::cast)
            .toList();
  }

  static Properties english() throws IOException {
    Properties messages = new Properties();
    try (InputStream in = ErrorCatalogTest.class.getResourceAsStream("/i18n/messages.properties")) {
      messages.load(new InputStreamReader(in, StandardCharsets.UTF_8));
    }
    return messages;
  }

  @Test
  void findsTheCodes() {
    assertThat(allCodes()).containsAll(List.of(CommonError.values()));
  }

  @Test
  void everyCodeIsWellFormedAndUsedOnce() {
    List<String> codes = allCodes().stream().map(ErrorCode::code).toList();

    assertThat(codes).allMatch(code -> code.matches("[A-Z]{2,5}-\\d{3}")).doesNotHaveDuplicates();
  }

  @Test
  void everyCodeHasATitle() throws IOException {
    Properties messages = english();

    assertThat(allCodes())
        .allSatisfy(error ->
            assertThat(messages.getProperty("error." + error.code() + ".title"))
                .as("error.%s.title in messages.properties", error.code())
                .isNotBlank());
  }

  @Test
  void everyFieldErrorCodeHasAMessage() throws IOException {
    Properties messages = english();

    assertThat(InvalidField.CODES)
        .allSatisfy(code ->
            assertThat(messages.getProperty("validation." + code))
                .as("validation.%s in messages.properties", code)
                .isNotBlank());
  }

  @ParameterizedTest
  @EnumSource(CommonError.class)
  void forStatusFindsEachCommonCode(CommonError error) {
    assertThat(CommonError.forStatus(error.status().value())).isEqualTo(error);
  }

  @Test
  void aStatusWithoutItsOwnCodeIsUnexpected() {
    assertThat(CommonError.forStatus(418)).isEqualTo(CommonError.UNEXPECTED);
  }
}
