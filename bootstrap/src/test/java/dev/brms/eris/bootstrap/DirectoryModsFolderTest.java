// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ModsFolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;

class DirectoryModsFolderTest extends ModsFolderContract {

    @TempDir Path mods;

    @Override
    ModsFolder folderWith() throws IOException {
        TestJars.zip(mods.resolve("a.jar"), "META-INF/neoforge.mods.toml", "hello");
        TestJars.zip(mods.resolve("B.JAR"), "x", "y");
        Files.writeString(mods.resolve("c.jar"), "not a zip");
        TestJars.zip(mods.resolve("d.jar.disabled"), "x", "y");
        Files.writeString(mods.resolve("notes.txt"), "x");
        Files.createDirectories(mods.resolve("sub.jar"));
        Files.createDirectories(mods.resolve("nested"));
        TestJars.zip(mods.resolve("nested/e.jar"), "x", "y");
        return new DirectoryModsFolder(mods);
    }
}
