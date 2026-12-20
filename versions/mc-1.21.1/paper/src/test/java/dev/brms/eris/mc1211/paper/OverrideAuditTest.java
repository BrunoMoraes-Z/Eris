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
 * hand-written sources instead: every non-private method of every class in the binding that has the
 * same name and arity as a method of a superclass or an implemented interface must carry
 * {@code @Override}, so a Paper API change that removes a method is a compile error and not a
 * silently dead override.
 */
class OverrideAuditTest {

    private static final Path SOURCES = Path.of("src/main/java/dev/brms/eris/mc1211/paper");

    @Test
    void everyHandWrittenOverrideOfAStubIsAnnotated() throws Exception {
        List<String> missing = new ArrayList<>();
        try (Stream<Path> files = Files.list(SOURCES)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                String simple = file.getFileName().toString().replace(".java", "");
                Class<?> type =
                        Class.forName(
                                "dev.brms.eris.mc1211.paper." + simple,
                                false,
                                OverrideAuditTest.class.getClassLoader());
                audit(type, source.lines().toList(), missing);
            }
        }
        assertThat(missing).as("overrides without @Override").isEmpty();
    }

    private static boolean overridesSomething(Class<?> type, Method method) {
        List<Class<?>> supertypes = new ArrayList<>();
        collect(type, supertypes);
        for (Class<?> supertype : supertypes) {
            for (Method candidate : supertype.getDeclaredMethods()) {
                if (!java.lang.reflect.Modifier.isPrivate(candidate.getModifiers())
                        && !java.lang.reflect.Modifier.isStatic(candidate.getModifiers())
                        && candidate.getName().equals(method.getName())
                        && candidate.getParameterCount() == method.getParameterCount()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void collect(Class<?> type, List<Class<?>> out) {
        if (type.getSuperclass() != null) {
            out.add(type.getSuperclass());
            collect(type.getSuperclass(), out);
        }
        for (Class<?> iface : type.getInterfaces()) {
            out.add(iface);
            collect(iface, out);
        }
    }

    private static void audit(Class<?> type, List<String> lines, List<String> missing)
            throws IOException {
        for (Method method : type.getDeclaredMethods()) {
            if (method.isSynthetic()
                    || method.isBridge()
                    || java.lang.reflect.Modifier.isPrivate(method.getModifiers())
                    || java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            if (!overridesSomething(type, method)) {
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
