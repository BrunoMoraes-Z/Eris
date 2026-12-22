// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PluginGrantSettingsTest {

    private final List<String> warnings = new ArrayList<>();

    private PluginGrantSettings read(String text) {
        return PluginGrantSettings.read(ErisConfigFile.parse(text), warnings::add);
    }

    @Test
    void anEmptyFileMeansTheDefaults() {
        assertThat(read("")).isEqualTo(PluginGrantSettings.defaults());
        assertThat(PluginGrantSettings.defaults().nmsAuto()).isTrue();
        assertThat(PluginGrantSettings.defaults().paperIdentityAuto()).isTrue();
        assertThat(PluginGrantSettings.defaults().nmsDeny()).isEmpty();
        assertThat(PluginGrantSettings.defaults().paperIdentityDeny()).isEmpty();
        assertThat(warnings).isEmpty();
    }

    @Test
    void theGeneratedFileReadsAsTheDefaultsWithoutWarnings() {
        assertThat(read(ErisConfigTemplate.defaultText()))
                .isEqualTo(PluginGrantSettings.defaults());
        assertThat(warnings).isEmpty();
    }

    @Test
    void validValuesAreRead() {
        PluginGrantSettings s =
                read(
                        "[plugins]\nnms-auto = false\nnms-plugins = [\"A\"]\n"
                                + "nms-deny = [\"B\", \"C\"]\npaper-identity-auto = false\n"
                                + "paper-identity = [\"D\"]\npaper-identity-deny = [\"E\"]\n");

        assertThat(s.nmsAuto()).isFalse();
        assertThat(s.nmsPlugins()).containsExactly("A");
        assertThat(s.nmsDeny()).containsExactly("B", "C");
        assertThat(s.paperIdentityAuto()).isFalse();
        assertThat(s.paperIdentity()).containsExactly("D");
        assertThat(s.paperIdentityDeny()).containsExactly("E");
        assertThat(warnings).isEmpty();
    }

    @Test
    void aWrongTypeWarnsOncePerKeyAndTurnsTheAutomaticModesOff() {
        PluginGrantSettings s =
                read(
                        "[plugins]\nnms-auto = \"yes\"\nnms-deny = \"B\"\n"
                                + "paper-identity-auto = 1\npaper-identity-deny = [1, 2]\n"
                                + "nms-plugins = [\"Kept\"]\n");

        assertThat(s.nmsAuto()).isFalse();
        assertThat(s.nmsDeny()).isEmpty();
        assertThat(s.paperIdentityAuto()).isFalse();
        assertThat(s.paperIdentityDeny()).isEmpty();
        assertThat(s.nmsPlugins()).containsExactly("Kept");
        assertThat(warnings).hasSize(5);
        assertThat(warnings)
                .anyMatch(w -> w.contains("nms-auto") && w.contains("true or false"))
                .anyMatch(w -> w.contains("nms-deny") && w.contains("array"))
                .anyMatch(w -> w.contains("paper-identity-auto"))
                .anyMatch(w -> w.contains("paper-identity-deny"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "[plugins]\nnms-deny = [\"B\"\n",
                "[plugins]\nnms-deny [\"B\"]\n",
                "[plugins]\nnms-deny = \"B\"\n",
                "[plugins]\npaper-identity-deny = 3\n",
                "[plugins\nnms-deny = [\"B\"]\n",
                "[[plugins]]\nnms-deny = [\"B\"]\n",
                "[plugins]\nnms-deny = []\nnms-deny = [\"B\"]\n",
                "[other]\nx = [\n[plugins]\nnms-deny = [\"B\"]\n",
            })
    void aDenyListThatMayBeLostTurnsTheAutomaticModesOff(String text) {
        PluginGrantSettings s = read(text);

        assertThat(s.nmsAuto()).isFalse();
        assertThat(s.paperIdentityAuto()).isFalse();
        assertThat(warnings).anyMatch(w -> w.startsWith("Automatic NMS grants"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "[spark]\nenabled true\n[plugins]\nnms-deny = [\"B\"]\n",
                "[plugins]\nnms-plugins = 3\n",
                "[spark\n[plugins]\nnms-deny = [\"B\"]\n",
            })
    void aMistakeElsewhereLeavesTheAutomaticModesOn(String text) {
        PluginGrantSettings s = read(text);

        assertThat(s.nmsAuto()).isTrue();
        assertThat(s.paperIdentityAuto()).isTrue();
    }

    @Test
    void aFileThatCannotBeDecodedTurnsTheAutomaticModesOff(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("eris.toml");
        Files.write(file, new byte[] {'#', (byte) 0xE7, (byte) 0xE3, '\n'});

        PluginGrantSettings s = PluginGrantSettings.load(file, warnings::add);

        assertThat(s.nmsAuto()).isFalse();
        assertThat(s.paperIdentityAuto()).isFalse();
        assertThat(warnings).singleElement().asString().contains("cannot be read");
        assertThat(PluginGrantSettings.load(dir.resolve("none.toml"), warnings::add))
                .isEqualTo(PluginGrantSettings.defaults());
    }

    @Test
    void theListsAreImmutableCopies() {
        List<String> source = new ArrayList<>(List.of("X"));
        PluginGrantSettings s =
                new PluginGrantSettings(true, source, List.of(), true, List.of(), List.of());
        source.add("Y");

        assertThat(s.nmsPlugins()).containsExactly("X");
    }
}
