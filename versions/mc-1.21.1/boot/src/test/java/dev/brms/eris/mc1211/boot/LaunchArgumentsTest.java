// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bootstrap.core.LaunchRequest.PlatformEntry;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class LaunchArgumentsTest {

    private static final Path ROOT = Path.of("maven-root");

    @Test
    void noEntriesAddNothing() {
        List<String> args = new ArrayList<>(List.of("x"));
        NeoForgeServerLauncher.appendPlatforms(args, List.of());
        assertThat(args).containsExactly("x");
    }

    @Test
    void oneEntryKeepsTheOriginalForm() {
        List<String> args = new ArrayList<>();
        NeoForgeServerLauncher.appendPlatforms(args, List.of(new PlatformEntry(ROOT, "a:b:1")));
        assertThat(args)
                .containsExactly("--fml.mavenRoots", ROOT.toString(), "--fml.mods", "a:b:1");
    }

    @Test
    void severalEntriesShareOneRootAndJoinCoordinatesWithCommas() {
        List<String> args = new ArrayList<>();
        NeoForgeServerLauncher.appendPlatforms(
                args, List.of(new PlatformEntry(ROOT, "a:b:1"), new PlatformEntry(ROOT, "c:d:2")));
        assertThat(args)
                .containsExactly("--fml.mavenRoots", ROOT.toString(), "--fml.mods", "a:b:1,c:d:2");
    }
}
