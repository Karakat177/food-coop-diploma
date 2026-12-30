package kz.foodcoop;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** NFR-01: no untranslated strings in the backend. */
class TranslationsTest {
    private static Properties load(String file) throws IOException {
        var p = new Properties();
        try (var in = new InputStreamReader(TranslationsTest.class.getResourceAsStream(file), StandardCharsets.UTF_8)) {
            p.load(in);
        }
        return p;
    }

    @Test
    void sameKeysInBothLanguages() throws IOException {
        assertThat(load("/messages_kk.properties").keySet()).isEqualTo(load("/messages.properties").keySet());
    }

    @Test
    void everyErrorCodeIsTranslated() throws IOException {
        var ru = load("/messages.properties");
        var pattern = Pattern.compile("(?:badRequest|conflict|forbidden|unauthorized)\\(\"([A-Z_]+)\"|HttpStatus\\.[A-Z_]+, \"([A-Z_]+)\"");
        try (var files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                var m = pattern.matcher(Files.readString(f));
                while (m.find()) assertThat(ru).containsKey(m.group(1) != null ? m.group(1) : m.group(2));
            }
        }
    }
}
