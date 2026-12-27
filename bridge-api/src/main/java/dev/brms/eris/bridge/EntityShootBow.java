// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real player or a mob is about to shoot a bow or a crossbow (ADR-065; Bukkit {@code
 * EntityShootBowEvent}), once for each projectile of the shot. The projectile is made and aimed but
 * not in the world yet: {@link EntitySpawn} follows when it is added. A cancel ends the whole shot,
 * the later projectiles of a Multishot included, and costs neither ammunition nor durability.
 *
 * <p>Bukkit's {@code setConsumeItem} is not here: nothing in Paper 1.21.1 reads it for this event,
 * so the binding only stores it.
 *
 * <p>Not {@link Vetoable}: a shot a mod refused fires nothing. Main-thread confined: a handler must
 * not retain the instance.
 */
public final class EntityShootBow {

    private final LivingEntityBridge shooter;
    private final LiveStack bow;
    private final ItemSnapshot consumable;
    private final EntityBridge projectile;
    private final boolean offHand;
    private final float force;
    private boolean projectileReplaced;
    private boolean cancelled;

    /**
     * @param bow the weapon's own stack: Bukkit hands out a mirror, and plugins change it there
     * @param consumable the ammunition of this projectile; a copy, since the projectile has its own
     * @param projectile usable while the event runs although it is not in the world
     * @param force the launch speed for a player or a crossbow, 0.8 for a skeleton, as on Paper
     */
    public EntityShootBow(
            LivingEntityBridge shooter,
            LiveStack bow,
            ItemSnapshot consumable,
            EntityBridge projectile,
            boolean offHand,
            float force) {
        this.shooter = Objects.requireNonNull(shooter, "shooter");
        this.bow = Objects.requireNonNull(bow, "bow");
        this.consumable = Objects.requireNonNull(consumable, "consumable");
        this.projectile = Objects.requireNonNull(projectile, "projectile");
        this.offHand = offHand;
        this.force = force;
    }

    public LivingEntityBridge shooter() {
        return shooter;
    }

    public LiveStack bow() {
        return bow;
    }

    public ItemSnapshot consumable() {
        return consumable;
    }

    /** The projectile of the game, also after {@link #projectileReplaced(boolean)}. */
    public EntityBridge projectile() {
        return projectile;
    }

    public boolean offHand() {
        return offHand;
    }

    public float force() {
        return force;
    }

    /**
     * Whether a plugin put another entity in the projectile's place. The platform then does not add
     * its own projectile, and the shot goes on and costs what it always does. The plugin has added
     * the other entity itself; the platform needs not know it.
     */
    public boolean projectileReplaced() {
        return projectileReplaced;
    }

    public void projectileReplaced(boolean replaced) {
        this.projectileReplaced = replaced;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
