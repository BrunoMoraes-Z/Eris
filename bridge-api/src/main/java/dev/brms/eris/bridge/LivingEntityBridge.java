// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A living entity (mob, animal, player). Thread rules as in {@link EntityBridge}. */
public interface LivingEntityBridge extends EntityBridge {

    /** Current health in half hearts (racy snapshot). */
    @AnyThread
    double health();

    /** Maximum health, the value of the max-health attribute (racy snapshot). */
    @AnyThread
    double maxHealth();

    /**
     * Sets the health, clamped to {@code [0, maxHealth()]}. Zero kills the entity through the
     * game's normal death path, so mods and the death hook see it.
     */
    @MainThread
    void setHealth(double health);

    /** The effects active now, vanilla and modded (racy snapshot). */
    @AnyThread
    java.util.List<EffectInfo> effects();

    /**
     * Applies an effect, replacing a weaker one of the same type the way Bukkit's {@code force}
     * flag does.
     *
     * @return {@code false} when the key is not an effect or the entity refuses it
     */
    @MainThread
    boolean addEffect(EffectInfo effect);

    /** Removes an effect by key; {@code false} when it was not active. */
    @MainThread
    boolean removeEffect(String key);

    /**
     * The stack in an equipment slot; never {@code null}: an empty slot is the empty snapshot, and
     * the binding maps that to Paper's per-entity behaviour (a player's inventory answers {@code
     * null}, a mob's equipment an air stack). Main thread only on purpose: reading a slot encodes
     * data components with registry-aware codecs and the game offers no safe racy read of them.
     */
    @MainThread
    ItemSnapshot equipment(EquipmentSlotKind slot);

    /** Puts a stack into an equipment slot (an empty snapshot clears it). */
    @MainThread
    void setEquipment(EquipmentSlotKind slot, ItemSnapshot stack);

    /** The chance that the stack in the slot drops on death, 0 to 1 (1 for players). */
    @AnyThread
    float dropChance(EquipmentSlotKind slot);

    /** Sets the drop chance of a slot; ignored for players. */
    @MainThread
    void setDropChance(EquipmentSlotKind slot, float chance);

    /** The air supply left in ticks (racy snapshot). */
    @AnyThread
    int remainingAir();

    /** Sets the air supply. */
    @MainThread
    void setRemainingAir(int ticks);

    /** The air supply when full. */
    @AnyThread
    int maximumAir();

    /**
     * Hurts the entity with generic damage attributed to {@code source} (or none when {@code null})
     * through the game's own damage path, so armour, mods and the death hook see it.
     */
    @MainThread
    void damage(double amount, EntityBridge source);

    /**
     * The virtual {@code Mob#getTarget()} as the bridge of that handle, whatever its state (dead,
     * removed or in another world, as Paper); empty when none or the entity is not a {@code Mob}
     * (racy snapshot).
     */
    @AnyThread
    java.util.Optional<LivingEntityBridge> target();

    /**
     * Sets the target (ADR-027, Paper {@code CraftMob#setTarget} without the event): {@code null}
     * clears; a no-op for a non-{@code Mob} and when the target is already the given one; otherwise
     * {@code Mob#setTarget} with the handle, with no liveness, removal or world check. A mod's
     * {@code LivingChangeTargetEvent} may cancel or redirect it, which is a silent result. Off the
     * server thread the call is queued to the next tick.
     */
    @MainThread
    void setTarget(LivingEntityBridge target);

    /** Whether the entity has AI: {@code Mob && !isNoAi()}, {@code false} for any other entity. */
    @AnyThread
    boolean hasAi();

    /**
     * Switches AI on or off ({@code Mob#setNoAi(!ai)}, Paper {@code setAI}); a no-op for a
     * non-{@code Mob}. Applies to mod mobs as well. Off the server thread the call is queued to the
     * next tick.
     */
    @MainThread
    void setAi(boolean ai);

    /** Whether the entity is fall-flying, shared flag 7 (racy snapshot; ADR-022 Amendment C). */
    @AnyThread
    boolean isGliding();

    /** Sets the fall-flying flag as Paper does (the game may clear it on the next tick). */
    @MainThread
    void setGliding(boolean gliding);

    /** Whether the entity is swimming, {@code Entity#isSwimming} (racy snapshot). */
    @AnyThread
    boolean isSwimming();

    /** Sets the swimming flag as Paper does ({@code Entity#setSwimming}). */
    @MainThread
    void setSwimming(boolean swimming);

    // --- ADR-051: the defaults throw until the platform implements them, then they go ---------

    /**
     * The age as Paper's {@code Ageable#getAge} (racy snapshot). An {@code AgeableMob} answers its
     * own: negative for a baby that is growing up, positive for a breeding cooldown. A zombie,
     * piglin or zoglin only has a baby flag and answers -1 or 0. Any other entity, and one that is
     * gone, answers 0.
     */
    @AnyThread
    default int age() {
        throw new UnsupportedOperationException("LivingEntityBridge#age");
    }

    /**
     * Sets the age of an {@code AgeableMob}; for an entity that only has a baby flag a negative age
     * makes a baby and any other an adult. A no-op for every other entity. The binding keeps
     * Paper's rule that {@code setBaby} and {@code setAdult} write only when the answer changes.
     */
    @MainThread
    default void setAge(int age) {
        throw new UnsupportedOperationException("LivingEntityBridge#setAge");
    }
}
