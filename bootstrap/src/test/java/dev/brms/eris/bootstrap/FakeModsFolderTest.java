// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ModsFolder;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

/** The in-memory {@link ModsFolder} used by pure tests honours the same contract. */
class FakeModsFolderTest extends ModsFolderContract {

    static final class FakeModsFolder implements ModsFolder {
        @Override
        public List<String> jarNames() {
            return List.of("a.jar", "B.JAR", "c.jar");
        }

        @Override
        public Optional<String> readText(String jarName, List<String> nested, String entry)
                throws IOException {
            if (jarName.equals("c.jar")) {
                throw new IOException("zip END header not found");
            }
            if (jarName.equals("a.jar") && nested.equals(List.of("in.jar"))) {
                return entry.equals("x") ? Optional.of("nested") : Optional.empty();
            }
            if (jarName.equals("B.JAR") && entry.equals("big")) {
                throw new IOException("big is larger than the cap");
            }
            return jarName.equals("a.jar")
                            && nested.isEmpty()
                            && entry.equals("META-INF/neoforge.mods.toml")
                    ? Optional.of("hello")
                    : Optional.empty();
        }
    }

    @Override
    ModsFolder folderWith() {
        return new FakeModsFolder();
    }
}
