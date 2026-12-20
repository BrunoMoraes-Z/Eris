// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ModsFolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.io.TempDir;

class DirectoryModsFolderTest extends ModsFolderContract {

    @TempDir Path mods;

    @Override
    ModsFolder folderWith() throws IOException {
        TestJars.zip(
                mods.resolve("a.jar"),
                Map.of(
                        "META-INF/neoforge.mods.toml",
                        "hello".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        "in.jar",
                        TestJars.zipBytes("x", "nested")));
        // A "zip bomb": 8 MB of zeros deflate to a few KB, far over the 4 MB entry cap.
        TestJars.zip(
                mods.resolve("B.JAR"), Map.of("big", new byte[ModsFolder.MAX_ENTRY_BYTES * 2]));
        Files.writeString(mods.resolve("c.jar"), "not a zip");
        TestJars.zip(mods.resolve("d.jar.disabled"), "x", "y");
        Files.writeString(mods.resolve("notes.txt"), "x");
        Files.createDirectories(mods.resolve("sub.jar"));
        Files.createDirectories(mods.resolve("nested"));
        TestJars.zip(mods.resolve("nested/e.jar"), "x", "y");
        return new DirectoryModsFolder(mods);
    }
}
