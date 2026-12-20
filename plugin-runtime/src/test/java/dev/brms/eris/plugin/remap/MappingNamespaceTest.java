// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import static dev.brms.eris.plugin.remap.MappingNamespace.Action.ALREADY_MOJANG;
import static dev.brms.eris.plugin.remap.MappingNamespace.Action.LIBRARY_WITHOUT_NAMESPACE;
import static dev.brms.eris.plugin.remap.MappingNamespace.Action.PAPER_PLUGIN_WITHOUT_NAMESPACE;
import static dev.brms.eris.plugin.remap.MappingNamespace.Action.REMAP;
import static dev.brms.eris.plugin.remap.MappingNamespace.Action.UNKNOWN;
import static dev.brms.eris.plugin.remap.MappingNamespace.Kind.LIBRARY;
import static dev.brms.eris.plugin.remap.MappingNamespace.Kind.PLUGIN;
import static dev.brms.eris.plugin.remap.MappingNamespace.decide;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** One test per row of the ADR-017 detection table (Paper build 133's PluginRemapper). */
class MappingNamespaceTest {

    @Test
    void pluginMojang() {
        assertThat(decide("mojang", PLUGIN, false)).isEqualTo(ALREADY_MOJANG);
    }

    @Test
    void pluginMojangPlusYarn() {
        assertThat(decide("mojang+yarn", PLUGIN, false)).isEqualTo(ALREADY_MOJANG);
    }

    @Test
    void pluginSpigot() {
        assertThat(decide("spigot", PLUGIN, false)).isEqualTo(REMAP);
        assertThat(decide("spigot", PLUGIN, true)).isEqualTo(REMAP);
    }

    @Test
    void pluginWithPluginYmlAndNoKeyIsTreatedAsSpigot() {
        assertThat(decide(null, PLUGIN, false)).isEqualTo(REMAP);
    }

    @Test
    void paperPluginWithNoKeyIsTreatedAsMojang() {
        assertThat(decide(null, PLUGIN, true)).isEqualTo(PAPER_PLUGIN_WITHOUT_NAMESPACE);
    }

    @Test
    void libraryMojang() {
        assertThat(decide("mojang", LIBRARY, false)).isEqualTo(ALREADY_MOJANG);
        assertThat(decide("mojang+yarn", LIBRARY, false)).isEqualTo(ALREADY_MOJANG);
    }

    @Test
    void libraryWithNoKeyIsNotRemapped() {
        assertThat(decide(null, LIBRARY, false)).isEqualTo(LIBRARY_WITHOUT_NAMESPACE);
    }

    @Test
    void librarySpigotIsRemapped() {
        // Not in the ADR table; read from PluginRemapper's bytecode: only mojang and a missing key
        // skip a library, so "spigot" falls through to the remap.
        assertThat(decide("spigot", LIBRARY, false)).isEqualTo(REMAP);
    }

    @Test
    void anyOtherValueIsAnError() {
        assertThat(decide("official", PLUGIN, false)).isEqualTo(UNKNOWN);
        assertThat(decide("Spigot", LIBRARY, false)).isEqualTo(UNKNOWN);
        assertThat(decide("", PLUGIN, true)).isEqualTo(UNKNOWN);
    }
}
