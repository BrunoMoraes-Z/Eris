// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bootstrap.core.ModsFolder;
import java.io.IOException;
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
}
