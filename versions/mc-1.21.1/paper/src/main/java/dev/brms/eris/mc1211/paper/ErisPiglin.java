// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPiglin;

/** A piglin (ADR-071 W2), a baby or not. The rest of what the interface adds is not implemented. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisPiglin extends UnsupportedPiglin {

    public ErisPiglin(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    /** As {@code CraftPiglinAbstract} and {@code CraftZombie}: the age tells a baby. */
    @Override
    public boolean isBaby() {
        return !isAdult();
    }

    @Override
    public void setBaby(boolean baby) {
        if (baby) {
            setBaby();
        } else {
            setAdult();
        }
    }
}
