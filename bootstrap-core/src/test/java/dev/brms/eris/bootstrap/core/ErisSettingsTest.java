// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.meta.config.ErisConfigTemplate;
import org.junit.jupiter.api.Test;

class ErisSettingsTest {

    @Test
    void defaultsEnableSpark() {
        assertThat(ErisSettings.defaults().sparkEnabled()).isTrue();
        assertThat(ErisSettings.parse("").sparkEnabled()).isTrue();
        assertThat(ErisSettings.parse("[plugins]\nenabled = false\n").sparkEnabled()).isTrue();
    }

    @Test
    void sparkCanBeSwitchedOff() {
        assertThat(ErisSettings.parse("# c\n[spark]\nenabled = false # off\n").sparkEnabled())
                .isFalse();
        assertThat(ErisSettings.parse("[spark]\r\nenabled=true\r\n").sparkEnabled()).isTrue();
    }

    @Test
    void onlyTheSparkTableCounts() {
        assertThat(ErisSettings.parse("[other]\nenabled = false\n").sparkEnabled()).isTrue();
    }

    @Test
    void aNonBooleanValueIsAUsageError() {
        assertThatThrownBy(() -> ErisSettings.parse("[spark]\nenabled = \"no\"\n"))
                .isInstanceOf(ErisException.UsageError.class)
                .hasMessageContaining("[spark] enabled");
    }

    @Test
    void remapperKeysDefaultToOnWithoutALocalJar() {
        assertThat(ErisSettings.parse("").remapSpigot()).isTrue();
        assertThat(ErisSettings.parse("").remapSpigotPaperJar()).isEmpty();
    }

    @Test
    void readsTheRemapperKeysFromThePluginsTable() {
        ErisSettings settings =
                ErisSettings.parse(
                        "[plugins]\nremap-spigot = false # off\n"
                                + "remap-spigot-paper-jar = \"paper/p.jar\"\n");

        assertThat(settings.remapSpigot()).isFalse();
        assertThat(settings.remapSpigotPaperJar()).contains("paper/p.jar");
        assertThat(settings.sparkEnabled()).isTrue();
    }

    @Test
    void anEmptyPaperJarPathMeansNone() {
        assertThat(
                        ErisSettings.parse("[plugins]\nremap-spigot-paper-jar = \"\"\n")
                                .remapSpigotPaperJar())
                .isEmpty();
    }

    @Test
    void aBadRemapperValueIsAUsageError() {
        assertThatThrownBy(() -> ErisSettings.parse("[plugins]\nremap-spigot = 1\n"))
                .isInstanceOf(ErisException.UsageError.class)
                .hasMessageContaining("[plugins] remap-spigot");
        assertThatThrownBy(() -> ErisSettings.parse("[plugins]\nremap-spigot-paper-jar = true\n"))
                .isInstanceOf(ErisException.UsageError.class);
    }

    @Test
    void theCommentedDefaultFileReadsAsTheDefaults() {
        assertThat(ErisSettings.parse(ErisConfigTemplate.defaultText()))
                .isEqualTo(ErisSettings.defaults());
    }

    @Test
    void theErrorNamesTheKeyAndTheValue() {
        assertThatThrownBy(() -> ErisSettings.parse("[spark]\nenabled = maybe\n"))
                .isInstanceOf(ErisException.UsageError.class)
                .hasMessage("eris.toml: [spark] enabled must be true or false, got maybe");
    }
}
