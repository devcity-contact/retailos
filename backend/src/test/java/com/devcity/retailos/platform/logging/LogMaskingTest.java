package com.devcity.retailos.platform.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CORE-09: phone numbers, e-mails, tokens and PINs never reach a log line in full. */
class LogMaskingTest {

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        // Phone numbers keep their last three digits.
        "mobile                | sms to 0771234567 sent        | sms to ***567 sent",
        "mobile with spaces    | call 077 123 4567.            | call ***567.",
        "mobile with dashes    | call 077-123-4567             | call ***567",
        "landline              | shop 0112345678               | shop ***678",
        "+94                   | to +94771234567               | to ***567",
        "+94 with spaces       | to +94 77 123 4567            | to ***567",
        "0094                  | to 0094771234567              | to ***567",
        "other country         | to +44 20 7946 0958           | to ***958",
        "in JSON               | `{\"phone\":\"0771234567\"}`  | `{\"phone\":\"***567\"}`",
        // E-mails keep only the domain.
        "e-mail                | sent to nimal.perera@example.lk | sent to ***@example.lk",
        "e-mail with plus      | <a+b@mail.example.com>        | <***@mail.example.com>",
        // Tokens and credentials.
        "bearer token          | Authorization: Bearer abc.def-ghi | Authorization: ***",
        "basic credentials     | got Basic dXNlcjpwYXNz        | got Basic ***",
        "JWT                   | token eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln here | token ***"
            + " here",
        "token in a query      | GET /sync?token=abc123&page=2 | GET /sync?token=***&page=2",
        "refresh token in JSON | `{\"refreshToken\":\"r-1\",\"x\":1}` | `{\"refreshToken\":\"***\","
            + "\"x\":1}`",
        "api key               | api_key: k-123, next          | api_key: ***, next",
        "cookie                | Cookie=SESSION=abc            | Cookie=***",
        // PINs and passwords.
        "pin field             | pin=1234 for user u-1         | pin=*** for user u-1",
        "manager PIN in JSON   | `{\"managerPin\": \"4321\"}`  | `{\"managerPin\": \"***\"}`",
        "pin hash              | pin_hash=$2a$10$abc           | pin_hash=***",
        "password with quotes  | `password=\"a b\"`            | `password=\"***\"`",
        "PIN in words          | wrong PIN 9876 entered        | wrong PIN *** entered",
        "OTP in words          | otp 123456                    | otp ***",
        "client secret         | clientSecret: s3cr3t          | clientSecret: ***",
      })
  void masks(String what, String text, String masked) {
    assertThat(LogMasking.mask(text)).as(what).isEqualTo(masked);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "sale 0190a3b4-5c6d-7e8f-9a0b-077123456789 recorded",
        "receipt B01-R02-0771234567 printed",
        "total 1234.50 LKR, rate 0.0771234567",
        "took 10771234567 ns",
        "2026-12-07T04:30:12.345678Z request done in 12 ms",
        "shipping=free, spinner=on, tokens: 5",
        "pin_hash from app_user",
        "X-App-Version 1.6.0, PIN pad ready",
      })
  void leavesOtherTextAlone(String text) {
    assertThat(LogMasking.mask(text)).isEqualTo(text);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "plain text"})
  void keepsTextWithoutSecrets(String text) {
    assertThat(LogMasking.mask(text)).isEqualTo(text);
    assertThat(LogMasking.mask(null)).isNull();
  }
}
