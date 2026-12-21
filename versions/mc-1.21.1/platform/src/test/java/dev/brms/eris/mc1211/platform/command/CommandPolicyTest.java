// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class CommandPolicyTest {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris-test");

    @TempDir Path dir;

    private CommandPolicy load(String content) throws IOException {
        Path file = dir.resolve("eris.toml");
        Files.writeString(file, "[commands]\n" + content);
        return CommandPolicy.load(file, LOGGER);
    }

    @Test
    void anAbsentFileGivesPapersDefaultsAndIsNotCreated() {
        Path file = dir.resolve("eris.toml");
        assertThat(CommandPolicy.load(file, LOGGER)).isEqualTo(new CommandPolicy(true, false));
        assertThat(file).doesNotExist();
    }

    @Test
    void bothSwitchesAreRead() throws IOException {
        assertThat(load("plugin-overrides-vanilla = false\nplugin-overrides-mod = true\n"))
                .isEqualTo(new CommandPolicy(false, true));
        assertThat(load("# comment\nplugin-overrides-mod = true # trailing\n"))
                .isEqualTo(new CommandPolicy(true, true));
    }

    @Test
    void otherTablesAreNotRead() throws IOException {
        Path file = dir.resolve("eris.toml");
        Files.writeString(file, "[libraries]\nplugin-overrides-vanilla = false\n[commands]\n");
        assertThat(CommandPolicy.load(file, LOGGER)).isEqualTo(CommandPolicy.defaults());
    }

    @Test
    void aBadValueOrAnUnreadableFileFallsBackToTheDefault() throws IOException {
        assertThat(load("plugin-overrides-vanilla = \"no\"\nplugin-overrides-mod = true\n"))
                .isEqualTo(new CommandPolicy(true, true));
        assertThat(load("this is = = not toml [")).isEqualTo(CommandPolicy.defaults());
    }
}
