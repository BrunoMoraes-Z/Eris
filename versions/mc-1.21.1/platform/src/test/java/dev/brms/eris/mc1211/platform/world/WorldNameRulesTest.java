// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import dev.brms.eris.bridge.WorldCreation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WorldNameRulesTest {

    @TempDir Path container;

    private List<Path> loaded;

    @BeforeEach
    void mainWorld() throws IOException {
        loaded = List.of(Files.createDirectory(container.resolve("world")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "arena",
                "Arena_2",
                "my world",
                "mini/arena",
                "world_nether",
                "world2",
                "modsworld",
                "arena/mods",
                "console",
                "com10"
            })
    void acceptsAWorldName(String name) throws Exception {
        assertThat(WorldNameRules.folder(name, container, loaded))
                .isEqualTo(container.toAbsolutePath().normalize().resolve(name).normalize());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                ".",
                "..",
                "../up",
                "a/..",
                "a/../../up",
                "a//b",
                "a/",
                "/abs",
                "C:/abs",
                "C:abs",
                "back\\slash",
                "what?",
                "star*",
                "pipe|",
                "quote\"",
                "less<",
                "tab\t",
                "nul\u0000",
                "trailing.",
                "trailing ",
                " leading",
                "CON",
                "nul",
                "com1",
                "LPT9.txt",
                "a/aux",
                "world",
                "World",
                "world/inside",
                "WORLD/dimensions",
                "mods",
                "Config",
                "PLUGINS",
                "libraries",
                "logs",
                "crash-reports",
                "defaultconfigs",
                "versions",
                "cache",
                ".eris",
                ".ERIS/x",
                "mods/arena"
            })
    void refusesAName(String name) {
        WorldRefusal refusal =
                catchThrowableOfType(
                        WorldRefusal.class, () -> WorldNameRules.folder(name, container, loaded));
        assertThat(refusal).as(name).isNotNull();
        assertThat(refusal.reason()).isEqualTo(WorldCreation.Reason.NAME);
    }

    @Test
    void refusesTheParentOfALoadedWorld() throws Exception {
        Path nested = Files.createDirectories(container.resolve("group/live"));
        WorldRefusal refusal =
                catchThrowableOfType(
                        WorldRefusal.class,
                        () -> WorldNameRules.folder("Group", container, List.of(nested)));
        assertThat(refusal.reason()).isEqualTo(WorldCreation.Reason.NAME);
    }

    @Test
    void refusesAFileInTheWay() throws Exception {
        Files.writeString(container.resolve("server.properties"), "a=b");
        for (String name : List.of("server.properties", "server.properties/world")) {
            WorldRefusal refusal =
                    catchThrowableOfType(
                            WorldRefusal.class,
                            () -> WorldNameRules.folder(name, container, loaded));
            assertThat(refusal.reason()).isEqualTo(WorldCreation.Reason.NOT_A_FOLDER);
        }
    }

    @Test
    void refusesALinkToAFolderItMayNotReach() throws Exception {
        Path mods = Files.createDirectory(container.resolve("mods"));
        link("sneaky", mods);
        link("alias", loaded.get(0));
        for (String name : List.of("sneaky", "sneaky/x", "alias", "alias/x")) {
            WorldRefusal refusal =
                    catchThrowableOfType(
                            WorldRefusal.class,
                            () -> WorldNameRules.folder(name, container, loaded));
            assertThat(refusal).as(name).isNotNull();
        }
    }

    /** A symbolic link, or on Windows without the right to make one, a directory junction. */
    private void link(String name, Path target) throws Exception {
        Path link = container.resolve(name);
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException e) {
            boolean windows = System.getProperty("os.name").startsWith("Windows");
            Assumptions.assumeTrue(windows, "no links here");
            Process process =
                    new ProcessBuilder(
                                    "cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .start();
            Assumptions.assumeTrue(process.waitFor() == 0, "no junction");
        }
    }
}
