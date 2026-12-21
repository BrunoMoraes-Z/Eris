// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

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
    void aWrongTypeWarnsOncePerKeyAndFallsBackToTheDefault() {
        PluginGrantSettings s =
                read(
                        "[plugins]\nnms-auto = \"yes\"\nnms-deny = \"B\"\n"
                                + "paper-identity-auto = 1\npaper-identity-deny = [1, 2]\n"
                                + "nms-plugins = [\"Kept\"]\n");

        assertThat(s.nmsAuto()).isTrue();
        assertThat(s.nmsDeny()).isEmpty();
        assertThat(s.paperIdentityAuto()).isTrue();
        assertThat(s.paperIdentityDeny()).isEmpty();
        assertThat(s.nmsPlugins()).containsExactly("Kept");
        assertThat(warnings).hasSize(4);
        assertThat(warnings)
                .anyMatch(w -> w.contains("nms-auto") && w.contains("true or false"))
                .anyMatch(w -> w.contains("nms-deny") && w.contains("array"))
                .anyMatch(w -> w.contains("paper-identity-auto"))
                .anyMatch(w -> w.contains("paper-identity-deny"));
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
