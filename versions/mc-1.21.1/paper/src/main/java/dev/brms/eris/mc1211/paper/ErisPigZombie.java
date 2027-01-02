// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPigZombie;

/**
 * A zombified piglin, which {@code PigZapEvent} demands by type (ADR-050). Anger, age and
 * conversion are not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisPigZombie extends UnsupportedPigZombie {

    public ErisPigZombie(ErisServer server, LivingEntityBridge bridge) {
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
