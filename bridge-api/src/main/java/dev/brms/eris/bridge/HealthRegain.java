// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A living entity in the world is about to regain health, fired on the main thread before its
 * health changes and after every mod had its say (ADR-043; Bukkit {@code EntityRegainHealthEvent}).
 * Every living entity and every source, mods included. A cancel, or an amount of zero or less,
 * heals nothing.
 *
 * <p>Writing the health directly ({@link LivingEntityBridge#setHealth(double)}, the dragon's end
 * crystals, some mods) does not come through here. Not {@link Vetoable}: a heal a mod stopped fires
 * nothing. Main-thread confined: a handler must not retain the instance.
 */
public final class HealthRegain {

    /** Why the entity heals, mirroring {@code EntityRegainHealthEvent.RegainReason}. */
    public enum Cause {
        /** Peaceful difficulty, and the slow healing of some mobs. */
        REGEN,
        /** A full food bar. */
        SATIATED,
        /** An animal was fed. */
        EATING,
        ENDER_CRYSTAL,
        /** Instant health, or harm on an undead. */
        MAGIC,
        /** The regeneration effect. */
        MAGIC_REGEN,
        WITHER_SPAWN,
        WITHER,
        /** A mod, or any source the platform does not know. */
        CUSTOM
    }

    private final LivingEntityBridge entity;
    private final Cause cause;
    private final boolean fast;
    private double amount;
    private boolean cancelled;

    /**
     * @param fast whether this is the fast healing of a player with a full food bar and saturation
     */
    public HealthRegain(LivingEntityBridge entity, double amount, Cause cause, boolean fast) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.amount = amount;
        this.cause = Objects.requireNonNull(cause, "cause");
        this.fast = fast;
    }

    public LivingEntityBridge entity() {
        return entity;
    }

    public Cause cause() {
        return cause;
    }

    public boolean fast() {
        return fast;
    }

    /** The health to add, in half hearts, before the limit of the maximum health. */
    public double amount() {
        return amount;
    }

    public void amount(double amount) {
        this.amount = amount;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
