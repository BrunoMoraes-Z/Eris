// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CopyOnWriteArrayList;

/** Shared by the ADR-057 tests. */
final class EnumFixtures {

    private EnumFixtures() {}

    /** Keeps what was logged, as {@code LEVEL message}. */
    static final class RecordingLogger implements System.Logger {
        final List<String> lines = new CopyOnWriteArrayList<>();

        List<String> at(Level level) {
            return lines.stream().filter(line -> line.startsWith(level + " ")).toList();
        }

        @Override
        public String getName() {
            return "eris-test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String message, Throwable thrown) {
            lines.add(level + " " + message);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            lines.add(level + " " + format);
        }
    }

    /** paper-api's own classes: the class path's jars, without the directory of rewritten enums. */
    static URLClassLoader originals() throws MalformedURLException {
        List<URL> jars = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (entry.endsWith(".jar")) {
                jars.add(Path.of(entry).toUri().toURL());
            }
        }
        return new URLClassLoader(jars.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
    }

    /** {@code NAME ordinal key} of every constant of an enum of any loader. */
    static List<String> constants(Class<?> type) throws ReflectiveOperationException, IOException {
        List<String> rows = new ArrayList<>();
        for (Object constant : type.getEnumConstants()) {
            Enum<?> value = (Enum<?>) constant;
            String key;
            try {
                key = String.valueOf(type.getMethod("getKey").invoke(constant));
            } catch (java.lang.reflect.InvocationTargetException e) {
                key = "no key";
            }
            rows.add(value.name() + " " + value.ordinal() + " " + key);
        }
        return rows;
    }
}
