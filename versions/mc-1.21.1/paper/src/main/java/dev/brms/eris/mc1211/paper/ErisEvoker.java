// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedEvoker;

/**
 * An evoker, with the raid members of {@link ErisRaider}. Its reads answer, neutrally where the
 * bridge carries nothing; writes without a contract are not implemented (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisEvoker extends UnsupportedEvoker {

    public ErisEvoker(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public org.bukkit.entity.Evoker.Spell getCurrentSpell() {
        return org.bukkit.entity.Evoker.Spell.NONE;
    }

    @Override
    public org.bukkit.entity.Spellcaster.Spell getSpell() {
        return org.bukkit.entity.Spellcaster.Spell.NONE;
    }

    @Override
    public org.bukkit.entity.Sheep getWololoTarget() {
        return null;
    }
}
