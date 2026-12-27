// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/**
 * A splash potion broke and is about to act on the entities around it (ADR-065; Bukkit {@code
 * PotionSplashEvent}). {@link ProjectileHit} fired before. Fired also when nobody is near or the
 * potion has no effect, but not for a water bottle. A cancel applies no effect and shows no
 * particles; the potion is gone in any case.
 *
 * <p>Not {@link Vetoable}: there is no NeoForge event. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class PotionSplash {

    /**
     * An entity the potion acts on.
     *
     * @param intensity from 0 to 1: the share of the effect it gets
     */
    public record Affected(LivingEntityBridge entity, double intensity) {
        public Affected {
            Objects.requireNonNull(entity, "entity");
            if (!(intensity >= 0 && intensity <= 1)) {
                throw new IllegalArgumentException("intensity " + intensity);
            }
        }
    }

    private final EntityBridge potion;
    private final ProjectileImpact impact;
    private List<Affected> affected;
    private boolean edited;
    private boolean cancelled;

    /**
     * @param affected who gets how much by the game's rules, each entity once
     */
    public PotionSplash(EntityBridge potion, ProjectileImpact impact, List<Affected> affected) {
        this.potion = Objects.requireNonNull(potion, "potion");
        this.impact = Objects.requireNonNull(impact, "impact");
        this.affected = List.copyOf(affected);
    }

    /** The potion; {@link ItemBridge#thrownItem} answers its item. */
    public EntityBridge potion() {
        return potion;
    }

    public ProjectileImpact impact() {
        return impact;
    }

    /** Who gets how much now, immutable. */
    public List<Affected> affected() {
        return affected;
    }

    /**
     * Replaces the list: exactly these entities get the effects, each at most once. An entity that
     * was not in it, even one far away, is allowed, as on Paper.
     */
    public void affected(List<Affected> affected) {
        this.affected = List.copyOf(affected);
        this.edited = true;
    }

    /** Whether a handler replaced the list; if not, the platform changes nothing of the splash. */
    public boolean edited() {
        return edited;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
