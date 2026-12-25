// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Keeps testkit/test-areas.properties complete (docs/TESTING.md). */
class TestAreasTest {

    private static final Path ROOT = Path.of(System.getProperty("eris.repoRoot", ".."));
    private static final Pattern GAME_TEST_CLASS =
            Pattern.compile("(?m)^\\s*@(?:[\\w.]+\\.)?GameTestHolder\\b");
    private static final Pattern SYSTEM_TEST_CLASS =
            Pattern.compile(
                    "(?m)^\\s*@(?:[\\w.]+\\.)?(Test|TestFactory|ParameterizedTest|RepeatedTest)\\b");
    private static final Pattern GAME_TEST_METHOD =
            Pattern.compile("(?ms)^\\s*@GameTest\\b.*?\\bvoid\\s+(\\w+)\\s*\\(");

    @Test
    void everyTestClassHasExactlyOneArea() throws IOException {
        List<String> assigned = new ArrayList<>();
        Properties areas = areas();
        for (String key : areas.stringPropertyNames()) {
            if (key.endsWith(".tests")) {
                assigned.addAll(list(areas, key));
            }
        }
        List<String> classes = new ArrayList<>();
        for (Path source : gameTestSources()) {
            classes.add(simpleName(source));
        }
        for (Path source : sources(ROOT.resolve("testkit/src/systemTest/java"))) {
            if (SYSTEM_TEST_CLASS.matcher(Files.readString(source)).find()) {
                classes.add(simpleName(source));
            }
        }

        assertThat(assigned).as("classes listed in two areas").doesNotHaveDuplicates();
        assertThat(assigned)
                .as("test classes without an area in testkit/test-areas.properties")
                .containsAll(classes);
    }

    @Test
    void neighboursAreKnownAreas() throws IOException {
        Properties areas = areas();
        for (String key : areas.stringPropertyNames()) {
            if (key.endsWith(".neighbours")) {
                for (String neighbour : list(areas, key)) {
                    assertThat(areas).as(key).containsKey(neighbour + ".tests");
                }
            } else {
                assertThat(areas).containsKey(key.replace(".tests", ".neighbours"));
            }
        }
    }

    /** The scope filter of the GameTest server selects by test name. */
    @Test
    void gameTestNamesAreUniqueAndNotGenerated() throws IOException {
        List<String> names = new ArrayList<>();
        for (Path source : gameTestSources()) {
            String text = Files.readString(source);
            assertThat(text)
                    .as("%s: -Peris.scope cannot select generated tests", source)
                    .doesNotContainPattern("(?m)^\\s*@GameTestGenerator\\b");
            Matcher method = GAME_TEST_METHOD.matcher(text);
            while (method.find()) {
                names.add(method.group(1).toLowerCase(Locale.ROOT));
            }
        }
        assertThat(names).isNotEmpty().doesNotHaveDuplicates();
    }

    private static Properties areas() throws IOException {
        Properties areas = new Properties();
        try (Reader reader =
                Files.newBufferedReader(
                        ROOT.resolve("testkit/test-areas.properties"), StandardCharsets.UTF_8)) {
            areas.load(reader);
        }
        return areas;
    }

    private static List<String> list(Properties areas, String key) {
        return Arrays.stream(areas.getProperty(key).split(","))
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .toList();
    }

    private static List<Path> gameTestSources() throws IOException {
        List<Path> found = new ArrayList<>();
        for (Path source : sources(ROOT.resolve("versions"))) {
            if (source.toString().replace('\\', '/').contains("/platform/src/gametest/java/")
                    && GAME_TEST_CLASS.matcher(Files.readString(source)).find()) {
                // The scope of the GameTest servers is read from the *GameTests.java files.
                assertThat(source.getFileName().toString()).endsWith("GameTests.java");
                found.add(source);
            }
        }
        assertThat(found).isNotEmpty();
        return found;
    }

    private static List<Path> sources(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(file -> file.toString().endsWith(".java")).toList();
        }
    }

    private static String simpleName(Path source) {
        return source.getFileName().toString().replace(".java", "");
    }
}
