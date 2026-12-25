// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * An entity is about to choose, change or drop its target (ADR-052). Bukkit: {@code
 * EntityTargetLivingEntityEvent}, which shares the handler list of {@code EntityTargetEvent}.
 *
 * <p>Fired after every mod had its say, so the payload is not {@link Vetoable}: a change a mod
 * refused fires nothing. Never fired when the target stays the same, for a plugin's own {@link
 * LivingEntityBridge#setTarget}, or for a target restored while an entity loads.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class EntityTarget {

    /** Why the target changes. The names are those of Bukkit's {@code TargetReason}. */
    public enum Reason {
        TARGET_DIED,
        CLOSEST_PLAYER,
        CLOSEST_ENTITY,
        TARGET_ATTACKED_ENTITY,
        TARGET_ATTACKED_NEARBY_ENTITY,
        TARGET_ATTACKED_OWNER,
        OWNER_ATTACKED_TARGET,
        FORGOT_TARGET,
        DEFEND_VILLAGE,
        REINFORCEMENT_TARGET,
        COLLISION,
        FOLLOW_LEADER,
        TEMPT,
        TARGET_OTHER_LEVEL,
        TARGET_INVALID,
        /** The game or a mod set a target at a place Eris has no name for. */
        UNKNOWN
    }

    private final EntityBridge entity;
    private final Reason reason;
    private Optional<EntityBridge> target;
    private boolean targetChanged;
    private boolean cancelled;

    public EntityTarget(EntityBridge entity, Optional<EntityBridge> target, Reason reason) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.target = Objects.requireNonNull(target, "target");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /** The entity that chooses. */
    public EntityBridge entity() {
        return entity;
    }

    public Reason reason() {
        return reason;
    }

    /** The new target; empty when the entity drops the one it has. */
    public Optional<EntityBridge> target() {
        return target;
    }

    /**
     * Replaces the new target; empty means none. The binding calls this only when a plugin changed
     * the target, so that {@link #targetChanged()} is exact. A target of a kind the game cannot use
     * at this place (for {@link Reason#TEMPT}, anything but a player) counts as empty.
     */
    public void target(Optional<EntityBridge> target) {
        this.target = Objects.requireNonNull(target, "target");
        this.targetChanged = true;
    }

    /** Whether a plugin replaced the target. */
    public boolean targetChanged() {
        return targetChanged;
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** A cancel leaves the entity with the target it had. */
    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
