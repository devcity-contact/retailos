package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Secrets never go in git (Security › Encryption and secrets). Any setting whose name looks like a
 * secret must be a bare environment variable, {@code ${NAME}}, with no default value. Only the local
 * and test profiles may give one, for the throwaway local database.
 */
class SecretsInConfigTest {

    static final Path RESOURCES = Path.of("src/main/resources");
    static final Pattern SECRET_KEY = Pattern.compile("^\\s*[\\w.-]*(password|secret|token|api-key|private-key|access-key|credentials)[\\w.-]*\\s*:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    static final Pattern BARE_VARIABLE = Pattern.compile("\\$\\{[A-Z][A-Z0-9_]*}");
    static final List<String> MAY_HAVE_LOCAL_DEFAULTS = List.of("application-local.yml", "application-test.yml");

    @Test
    void secretsAreBareEnvironmentVariables() throws IOException {
        try (Stream<Path> files = Files.list(RESOURCES)) {
            List<Path> configs = files.filter(p -> p.getFileName().toString().matches("application.*\\.(yml|yaml|properties)"))
                    .filter(p -> !MAY_HAVE_LOCAL_DEFAULTS.contains(p.getFileName().toString()))
                    .toList();
            assertThat(configs).isNotEmpty();
            for (Path config : configs) {
                List<String> lines = Files.readAllLines(config);
                for (int i = 0; i < lines.size(); i++) {
                    var line = SECRET_KEY.matcher(lines.get(i));
                    if (line.matches()) {
                        assertThat(line.group(2).trim())
                                .as("%s line %d must read the secret from an environment variable, with no default", config.getFileName(), i + 1)
                                .matches(BARE_VARIABLE);
                    }
                }
            }
        }
    }
}
