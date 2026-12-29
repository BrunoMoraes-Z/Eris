// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** An illager is about to cast a spell. Main thread; a handler must not retain the instance. */
public final class SpellCast {

    private final EntityBridge caster;
    private final String spell;
    private boolean cancelled;

    public SpellCast(EntityBridge caster, String spell) {
        this.caster = Objects.requireNonNull(caster, "caster");
        this.spell = Objects.requireNonNull(spell, "spell");
    }

    public EntityBridge caster() {
        return caster;
    }

    /**
     * The enum name of the game's {@code IllagerSpell}, such as {@code SUMMON_VEX}; the game gives
     * spells no serialized name. A value with no Bukkit constant means the event is not fired.
     */
    public String spell() {
        return spell;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
