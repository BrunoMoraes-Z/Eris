// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.loader.NmsGrants;
import java.util.List;
import org.junit.jupiter.api.Test;

/** ADR-036 item 5: a server whose only tier is facade-only does not arm the negotiation guard. */
class FacadeOnlyGuardTest {

    @Test
    void theGuardIsArmedOnlyByAFullGrant() {
        assertThat(PluginService.guardNeeded(NmsGrants.none())).isFalse();
        assertThat(PluginService.guardNeeded(NmsGrants.parse(List.of("protocollib")))).isTrue();
    }
}
