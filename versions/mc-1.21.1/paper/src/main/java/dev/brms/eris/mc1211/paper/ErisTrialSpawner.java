// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedTrialSpawner;

/** The {@code TrialSpawner} state (ADR-071 W1). What the interface adds is not implemented. */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisTrialSpawner extends UnsupportedTrialSpawner {

    ErisTrialSpawner(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }
}
