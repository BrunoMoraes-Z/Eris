// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * {@code @Override} has source retention, so it cannot be checked on classes. This audit reads the
 * hand-written sources instead: every method of a class that extends a generated stub and has the
 * same name and arity as a stub method must carry {@code @Override}, so a Paper API change that
 * removes a method is a compile error and not a silently dead override.
 */
class OverrideAuditTest {

    private static final Path SOURCES = Path.of("src/main/java/dev/brms/eris/mc1211/paper");

    @Test
    void everyHandWrittenOverrideOfAStubIsAnnotated() throws Exception {
        List<String> missing = new ArrayList<>();
        try (Stream<Path> files = Files.list(SOURCES)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                if (!source.contains(" extends Unsupported")) {
                    continue;
                }
                String simple = file.getFileName().toString().replace(".java", "");
                Class<?> type = Class.forName("dev.brms.eris.mc1211.paper." + simple);
                audit(type, source.lines().toList(), missing);
            }
        }
        assertThat(missing).as("overrides without @Override").isEmpty();
    }

    private static void audit(Class<?> type, List<String> lines, List<String> missing)
            throws IOException {
        Class<?> stub = type.getSuperclass();
        for (Method method : type.getDeclaredMethods()) {
            if (method.isSynthetic() || method.isBridge()) {
                continue;
            }
            boolean overrides = false;
            for (Method candidate : stub.getDeclaredMethods()) {
                if (candidate.getName().equals(method.getName())
                        && candidate.getParameterCount() == method.getParameterCount()) {
                    overrides = true;
                }
            }
            if (!overrides) {
                continue;
            }
            // Find declarations of that name at member indentation and look upwards.
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (line.startsWith("    ")
                        && !line.startsWith("     ")
                        && line.contains(" " + method.getName() + "(")
                        && !line.stripLeading().startsWith("return")) {
                    boolean annotated = false;
                    for (int j = i - 1; j >= 0 && lines.get(j).strip().startsWith("@"); j--) {
                        annotated |= lines.get(j).strip().startsWith("@Override");
                    }
                    if (!annotated) {
                        missing.add(
                                type.getSimpleName() + "#" + method.getName() + " line " + (i + 1));
                    }
                }
            }
        }
    }
}
