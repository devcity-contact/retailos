package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * DB-01: the migration scripts follow the rules in ../Doc/deployment.html#migrations. Names are
 * versioned and lower case, so their order is clear and Flyway's naming check never trips; and a
 * script only expands the schema (INV-13): dropping or renaming something needs the marker {@code
 * -- contract migration} with the reason, in a release after the code stopped using it.
 */
class MigrationScriptsTest {

  /**
   * V<version>__<what>.sql, e.g. V1__store_and_staff.sql or V2026_11_19_1__add_batch_status.sql.
   */
  static final Pattern NAME = Pattern.compile("V\\d+(_\\d+)*__[a-z0-9]+(_[a-z0-9]+)*\\.sql");

  /** Statements that break the previous release or a register one version behind (INV-13). */
  static final Pattern CONTRACTS =
      Pattern.compile(
          "\\b(drop\\s+(table|column|index|view|type|schema)|rename\\s+(column|to)"
              + "|alter\\s+column\\s+\\w+\\s+(type|set\\s+not\\s+null))\\b");

  static final String CONTRACT_MARKER = "-- contract migration";

  static List<Resource> scripts() throws IOException {
    return Arrays.asList(
        new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/**/*.sql"));
  }

  @Test
  void thereAreScripts() throws IOException {
    assertThat(scripts()).isNotEmpty();
  }

  @Test
  void namesAreVersionedAndLowerCase() throws IOException {
    assertThat(scripts())
        .extracting(Resource::getFilename)
        .allSatisfy(name -> assertThat(name).matches(NAME));
  }

  @Test
  void versionsAreUnique() throws IOException {
    List<String> versions =
        scripts().stream()
            .map(s -> s.getFilename().substring(1, s.getFilename().indexOf("__")))
            .toList();
    assertThat(versions).doesNotHaveDuplicates();
  }

  @Test
  void scriptsOnlyExpandTheSchemaUnlessMarked() throws IOException {
    for (Resource script : scripts()) {
      String sql = script.getContentAsString(StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
      if (!sql.contains(CONTRACT_MARKER)) {
        assertThat(CONTRACTS.matcher(withoutComments(sql)).find())
            .as("%s drops or renames something without '%s'", script.getFilename(), CONTRACT_MARKER)
            .isFalse();
      }
    }
  }

  @Test
  void theExpandOnlyCheckCatchesAContract() {
    assertThat(CONTRACTS.matcher(withoutComments("alter table sale\n  drop column note;")).find())
        .isTrue();
    assertThat(CONTRACTS.matcher("alter table sale rename column note to remark;").find()).isTrue();
    assertThat(CONTRACTS.matcher("drop table held_bill;").find()).isTrue();
    assertThat(CONTRACTS.matcher("create index sale_by_date on sale (business_date);").find())
        .isFalse();
    assertThat(CONTRACTS.matcher(withoutComments("-- we never drop table sale\n")).find())
        .isFalse();
  }

  /** Without "--" comments, so a comment that mentions dropping something isn't counted. */
  static String withoutComments(String sql) {
    return sql.replaceAll("--[^\\n]*", "").replaceAll("\\s+", " ");
  }
}
