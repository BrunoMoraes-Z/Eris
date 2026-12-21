// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.compat;

import dev.brms.eris.plugin.loader.NmsGrants;
import java.util.List;

/** Settings shared by the compat tests. */
final class CompatPolicyTestSupport {

    private CompatPolicyTestSupport() {}

    static CompatSettings auto() {
        return new CompatSettings(
                true,
                NmsGrants.parse(List.of()),
                NmsGrants.parse(List.of()),
                true,
                NmsGrants.parse(List.of()),
                NmsGrants.parse(List.of()));
    }
}
