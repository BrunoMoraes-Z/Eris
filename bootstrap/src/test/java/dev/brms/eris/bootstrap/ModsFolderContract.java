// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bootstrap.core.ModsFolder;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What every {@link ModsFolder} must do; run against the fake and the directory version. */
abstract class ModsFolderContract {

    /** A folder holding the given jars (name, entry, text) plus non-jar noise. */
    abstract ModsFolder folderWith() throws IOException;

    @Test
    void listsOnlyJarsSortedByLowerCaseName() throws IOException {
        assertThat(folderWith().jarNames()).containsExactly("a.jar", "B.JAR", "c.jar");
    }

    @Test
    void readsAnEntryOrReportsItAbsent() throws IOException {
        ModsFolder folder = folderWith();
        assertThat(folder.readText("a.jar", "META-INF/neoforge.mods.toml")).contains("hello");
        assertThat(folder.readText("a.jar", "missing.txt")).isEmpty();
    }

    @Test
    void anUnreadableJarIsAnIoException() throws IOException {
        ModsFolder folder = folderWith();
        assertThatThrownBy(() -> folder.readText("c.jar", "META-INF/neoforge.mods.toml"))
                .isInstanceOf(IOException.class);
    }

    @Test
    void readsAnEntryOfANestedJar() throws IOException {
        ModsFolder folder = folderWith();
        assertThat(folder.readText("a.jar", List.of("in.jar"), "x")).contains("nested");
        assertThat(folder.readText("a.jar", List.of("in.jar"), "nope")).isEmpty();
        assertThat(folder.readText("a.jar", List.of("missing.jar"), "x")).isEmpty();
    }

    @Test
    void anEntryOverTheCapIsAnIoExceptionNotAnOutOfMemoryError() throws IOException {
        ModsFolder folder = folderWith();
        assertThatThrownBy(() -> folder.readText("B.JAR", "big")).isInstanceOf(IOException.class);
    }
}
