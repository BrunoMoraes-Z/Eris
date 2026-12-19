// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Checks the packaged metadata: the pieces FML and Mixin read before any Eris code runs. */
class PlatformResourcesTest {

    @Test
    void modMetadataCarriesTheBuildVersionAndDeclaresTheMixinConfig() throws IOException {
        String toml = read("META-INF/neoforge.mods.toml");

        assertThat(toml)
                .contains("modId = \"eris\"")
                .contains("version = \"" + System.getProperty("eris.expected.version") + "\"")
                .contains("license = \"GPL-3.0-only\"")
                .contains("displayName = \"Eris\"")
                .contains("[[mixins]]")
                .contains("config = \"eris.mixins.json\"")
                .doesNotContain("${");
    }

    @Test
    void mixinConfigIsRequiredHasExplicitPriorityAndDefaultRequire() throws IOException {
        String json = read("eris.mixins.json");

        assertThat(json).containsPattern("\"required\"\\s*:\\s*true");
        assertThat(json).containsPattern("\"priority\"\\s*:\\s*\\d+");
        assertThat(json).containsPattern("\"defaultRequire\"\\s*:\\s*1");
        assertThat(json)
                .containsPattern("\"plugin\"\\s*:\\s*\"" + Pattern.quote(pluginClass()) + "\"");
    }

    @Test
    void everyListedMixinClassExists() throws IOException {
        String json = read("eris.mixins.json");
        Matcher pkg = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        assertThat(pkg.find()).isTrue();
        Matcher list = Pattern.compile("\"mixins\"\\s*:\\s*\\[([^\\]]*)\\]").matcher(json);
        assertThat(list.find()).isTrue();
        Matcher name = Pattern.compile("\"([^\"]+)\"").matcher(list.group(1));
        int count = 0;
        while (name.find()) {
            count++;
            String resource = (pkg.group(1) + "." + name.group(1)).replace('.', '/') + ".class";
            assertThat(getClass().getClassLoader().getResource(resource)).as(resource).isNotNull();
        }
        assertThat(count).isPositive();
    }

    @Test
    void mixinAuditRecordsOnlyWhatWasApplied() {
        assertThat(MixinAudit.isApplied("NeverAppliedMixin")).isFalse();

        MixinAudit.applied("net.example.Target", "dev.brms.eris.mc1211.platform.mixin.FakeMixin");

        assertThat(MixinAudit.isApplied("FakeMixin")).isTrue();
        assertThat(MixinAudit.describe()).contains("FakeMixin -> net.example.Target");
    }

    @Test
    void hooksStartInactiveSoPluginlessServersTakeTheFastExit() {
        assertThat(PlatformHooks.BRAND.active()).isFalse();
        assertThat(PlatformHooks.pluginsActive()).isFalse();
    }

    private static String pluginClass() {
        return "dev.brms.eris.mc1211.platform.mixin.ErisMixinPlugin";
    }

    private String read(String resource) throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as(resource).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
