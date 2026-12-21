// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.compat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.compat.PluginCompat.Source;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** ADR-036 item 5: the facade-only tier never enters the full grant set that guards and remaps. */
class FacadeOnlyDecisionsTest {

    private static PluginCompat decision(String name, boolean nms, boolean facadeOnly) {
        return new PluginCompat(
                name,
                "aa",
                nms,
                facadeOnly,
                Source.DATABASE,
                List.of(),
                false,
                Source.NONE,
                false,
                false,
                null);
    }

    private static CompatDecisions decisions(PluginCompat... all) {
        CompatSettings settings = CompatPolicyTestSupport.auto();
        return CompatDecisions.of(settings, List.of(all), Map.of());
    }

    @Test
    void facadeOnlyAloneHasNoFullGrant() {
        CompatDecisions d = decisions(decision("LuckPerms", false, true));
        assertThat(d.nmsGrants().isEmpty()).isTrue();
        assertThat(d.facadeOnlyGrants().granted("luckperms")).isTrue();
        assertThat(d.anyNms()).isFalse();
    }

    @Test
    void mixedKeepsTheTiersApart() {
        CompatDecisions d =
                decisions(decision("LuckPerms", false, true), decision("ProtocolLib", true, false));
        assertThat(d.nmsGrants().granted("protocollib")).isTrue();
        assertThat(d.nmsGrants().granted("luckperms")).isFalse();
        assertThat(d.facadeOnlyGrants().granted("protocollib")).isFalse();
    }
}
