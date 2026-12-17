package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * SET-14: the Sinhala and Tamil bundles have exactly the English keys, with the same placeholders,
 * and are written in their own script.
 */
class MessageBundlesTest {

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d+)[^}]*}");

  @ParameterizedTest(name = "{0}")
  @CsvSource({"messages_si.properties", "messages_ta.properties"})
  void hasExactlyTheEnglishKeys(String file) {
    Set<String> english = load("messages.properties").keySet();
    Set<String> translated = load(file).keySet();

    assertThat(translated)
        .as("keys in %s compared with messages.properties", file)
        .containsExactlyInAnyOrderElementsOf(english);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"messages_si.properties", "messages_ta.properties"})
  void usesTheSamePlaceholdersAsEnglish(String file) {
    Map<String, String> english = load("messages.properties");
    Map<String, String> translated = load(file);

    translated.forEach((key, text) ->
        assertThat(placeholders(text))
            .as("placeholders of %s in %s", key, file)
            .isEqualTo(placeholders(english.getOrDefault(key, ""))));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"messages.properties", "messages_si.properties", "messages_ta.properties"})
  void hasNoKeyTwice(String file) throws IOException {
    // In a properties file the later of two equal keys wins, silently: a placeholder left below
    // the real message replaced it.
    try (InputStream in = MessageBundlesTest.class.getResourceAsStream("/i18n/" + file)) {
      assertThat(in).as("src/main/resources/i18n/%s", file).isNotNull();
      List<String> keys =
          new String(in.readAllBytes(), StandardCharsets.UTF_8)
              .lines()
              .filter(line -> !line.isBlank() && !line.startsWith("#"))
              .map(line -> line.substring(0, line.indexOf('=')).strip())
              .toList();
      assertThat(keys).as("keys in %s", file).doesNotHaveDuplicates();
    }
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"messages.properties", "messages_si.properties", "messages_ta.properties"})
  void everyMessageIsUsable(String file) {
    load(file)
        .forEach((key, text) -> {
          assertThat(text).as("%s in %s", key, file).isNotBlank();
          // Throws on an unbalanced brace or quote, as Spring would when it formats the message.
          new MessageFormat(text);
        });
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "messages_si.properties, SINHALA",
    "messages_ta.properties, TAMIL",
  })
  void isWrittenInItsOwnScript(String file, Character.UnicodeScript script) {
    load(file)
        .forEach((key, text) ->
            assertThat(text.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == script))
                .as("%s in %s has no %s letters: English copied in?", key, file, script)
                .isTrue());
  }

  @Test
  void englishIsTheBaseBundle() {
    // English lives in messages.properties, the fallback for every language; a messages_en file
    // would be a second English copy to keep in step.
    assertThat(MessageBundlesTest.class.getResource("/i18n/messages_en.properties")).isNull();
    assertThat(load("messages.properties")).isNotEmpty();
  }

  private static Set<Integer> placeholders(String text) {
    Set<Integer> found = new TreeSet<>();
    Matcher matcher = PLACEHOLDER.matcher(text);
    while (matcher.find()) {
      found.add(Integer.parseInt(matcher.group(1)));
    }
    return found;
  }

  private static Map<String, String> load(String file) {
    try (InputStream in = MessageBundlesTest.class.getResourceAsStream("/i18n/" + file)) {
      assertThat(in).as("src/main/resources/i18n/%s", file).isNotNull();
      Properties properties = new Properties();
      try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
        properties.load(reader);
      }
      Map<String, String> messages = new TreeMap<>();
      properties.forEach((key, value) -> messages.put((String) key, (String) value));
      return messages;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
