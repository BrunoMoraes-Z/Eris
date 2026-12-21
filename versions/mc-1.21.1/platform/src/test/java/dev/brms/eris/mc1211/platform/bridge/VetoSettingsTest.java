// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.meta.config.ErisConfigTemplate;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class VetoSettingsTest {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris-test");

    @TempDir Path dir;

    @AfterEach
    void restore() {
        VetoSettings.reset();
    }

    private void load(String content) throws IOException {
        Path file = dir.resolve("eris.toml");
        Files.writeString(file, content);
        VetoSettings.load(file, LOGGER);
    }

    @Test
    void anAbsentFileAndTheDefaultFileAreAllOn() throws IOException {
        VetoSettings.load(dir.resolve("eris.toml"), LOGGER);
        assertThat(allOn()).isTrue();
        assertThat(dir.resolve("eris.toml")).doesNotExist();

        load(ErisConfigTemplate.defaultText());
        assertThat(allOn()).isTrue();
    }

    @Test
    void eachKeySwitchesOnlyItsOwnDomain() throws IOException {
        load("[plugins.veto]\nblocks = false\nchat = false\n");

        assertThat(VetoSettings.blocks).isFalse();
        assertThat(VetoSettings.chat).isFalse();
        assertThat(VetoSettings.interact).isTrue();
        assertThat(VetoSettings.entities).isTrue();
        assertThat(VetoSettings.inventory).isTrue();
        assertThat(VetoSettings.world).isTrue();
    }

    @Test
    void aMalformedValueFallsBackToItsDefault() throws IOException {
        load("[plugins.veto]\ninteract = \"no\"\nworld = false\n");

        assertThat(VetoSettings.interact).isTrue();
        assertThat(VetoSettings.world).isFalse();
    }

    @Test
    void aSecondLoadStartsFromTheDefaults() throws IOException {
        load("[plugins.veto]\nblocks = false\n");
        load("[spark]\nenabled = true\n");

        assertThat(allOn()).isTrue();
    }

    private static boolean allOn() {
        return VetoSettings.blocks
                && VetoSettings.interact
                && VetoSettings.entities
                && VetoSettings.inventory
                && VetoSettings.chat
                && VetoSettings.world;
    }
}
