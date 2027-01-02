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

    // --- ADR-066: the defaults throw until the platform implements them ------------------------

    /**
     * An attribute by registry key, a mod's included; empty when no attribute has the key or this
     * kind of entity does not have it, and when the entity is gone. Asking creates nothing in the
     * game ({@code AttributeMap#hasAttribute}).
     */
    @AnyThread
    default java.util.Optional<AttributeBridge> attribute(String key) {
        throw new UnsupportedOperationException("LivingEntityBridge#attribute");
    }

    /** The absorption hearts, in half hearts (racy snapshot). */
    @AnyThread
    default double absorption() {
        throw new UnsupportedOperationException("LivingEntityBridge#absorption");
    }

    /** Sets the absorption; the game limits it to the maximum-absorption attribute, as on Paper. */
    @MainThread
    default void setAbsorption(double amount) {
        throw new UnsupportedOperationException("LivingEntityBridge#setAbsorption");
    }

    /**
     * Heals through the game's own {@code LivingEntity#heal}, so a mod may change or stop it and
     * {@link EntityHooks#regainHealth()} fires once, with {@code cause}.
     */
    @MainThread
    default void heal(double amount, HealthRegain.Cause cause) {
        throw new UnsupportedOperationException("LivingEntityBridge#heal");
    }

    /**
     * Hurts the entity as {@link #damage(double, EntityBridge)}, with a damage type and origin of
     * the caller's choice.
     *
     * @throws IllegalArgumentException when no damage type has the key; nothing happens then
     */
    @MainThread
    default void damage(double amount, DamageRequest source) {
        throw new UnsupportedOperationException("LivingEntityBridge#damage(DamageRequest)");
    }

    /** The ticks left in which weaker hits do nothing (racy snapshot). */
    @AnyThread
    default int noDamageTicks() {
        throw new UnsupportedOperationException("LivingEntityBridge#noDamageTicks");
    }

    @MainThread
    default void setNoDamageTicks(int ticks) {
        throw new UnsupportedOperationException("LivingEntityBridge#setNoDamageTicks");
    }

    /**
     * The value {@link #noDamageTicks()} starts from after a hit. Read only: the game compiles it
     * into its code as a constant, so a write could not work.
     */
    @AnyThread
    default int maximumNoDamageTicks() {
        throw new UnsupportedOperationException("LivingEntityBridge#maximumNoDamageTicks");
    }

    /** The amount of the last hit, which a stronger one within the ticks above exceeds. */
    @AnyThread
    default double lastDamage() {
        throw new UnsupportedOperationException("LivingEntityBridge#lastDamage");
    }

    @MainThread
    default void setLastDamage(double amount) {
        throw new UnsupportedOperationException("LivingEntityBridge#setLastDamage");
    }

    /** The player who gets the credit if the entity dies now (racy snapshot). */
    @AnyThread
    default java.util.Optional<PlayerBridge> killer() {
        throw new UnsupportedOperationException("LivingEntityBridge#killer");
    }

    /**
     * Gives the credit to a player for the next 100 ticks, or to nobody for {@code null}, and makes
     * the player the last attacker, as Paper does. The game's {@code setLastHurtByPlayer} is not
     * that: it sets the ticks to the entity's age.
     */
    @MainThread
    default void setKiller(PlayerBridge player) {
        throw new UnsupportedOperationException("LivingEntityBridge#setKiller");
    }

    /**
     * Removes every effect the game's own way. An effect a mod refuses to remove stays.
     *
     * @return whether one was removed
     */
    @MainThread
    default boolean clearEffects() {
        throw new UnsupportedOperationException("LivingEntityBridge#clearEffects");
    }

    /**
     * {@code LivingEntity#hasLineOfSight}: false past 128 blocks and in another world. This is the
     * game's own check, which loads a chunk that lies between the two and is not loaded.
     */
    @MainThread
    default boolean hasLineOfSight(EntityBridge other) {
        throw new UnsupportedOperationException("LivingEntityBridge#hasLineOfSight(EntityBridge)");
    }

    /**
     * Whether no block is between the eyes and the place; false past 128 blocks and in another
     * world. It loads no chunk: as on Paper the look ends at one that is not loaded, with {@code
     * true}.
     */
    @MainThread
    default boolean hasLineOfSight(LocationRecord place) {
        throw new UnsupportedOperationException(
                "LivingEntityBridge#hasLineOfSight(LocationRecord)");
    }

    /**
     * The nearest entity on the line of sight, spectators left out, each box widened by its pick
     * radius. It loads no chunk.
     *
     * @param maxDistance in blocks, 1 to 120
     * @param ignoreBlocks see through blocks
     */
    @MainThread
    default java.util.Optional<EntityHit> targetEntity(int maxDistance, boolean ignoreBlocks) {
        throw new UnsupportedOperationException("LivingEntityBridge#targetEntity");
    }

    /**
     * Whether the entity may despawn: a {@code Mob} whose persistence is not required. False for
     * any other entity.
     */
    @AnyThread
    default boolean removeWhenFarAway() {
        throw new UnsupportedOperationException("LivingEntityBridge#removeWhenFarAway");
    }

    /**
     * Sets {@link #removeWhenFarAway()}; a no-op for a non-{@code Mob}. {@code true} clears the
     * mark also for a mob that has it from a name tag or a picked up item.
     */
    @MainThread
    default void setRemoveWhenFarAway(boolean remove) {
        throw new UnsupportedOperationException("LivingEntityBridge#setRemoveWhenFarAway");
    }

    /** Whether a {@code Mob} picks up items; empty for any other entity. */
    @AnyThread
    default java.util.Optional<Boolean> canPickUpItems() {
        throw new UnsupportedOperationException("LivingEntityBridge#canPickUpItems");
    }

    /**
     * Sets {@link #canPickUpItems()}.
     *
     * @return {@code false} for a non-{@code Mob}: the game has no such switch for a player
     */
    @MainThread
    default boolean setCanPickUpItems(boolean pickUp) {
        throw new UnsupportedOperationException("LivingEntityBridge#setCanPickUpItems");
    }

    /** Swings an arm, shown to the entity itself too when it is a player. */
    @MainThread
    default void swing(boolean offHand) {
        throw new UnsupportedOperationException("LivingEntityBridge#swing");
    }

    /**
     * Attacks as the entity would: {@code Player#attack} for a player, {@code doHurtTarget}
     * otherwise. Mods and the damage hooks see it.
     */
    @MainThread
    default void attack(EntityBridge target) {
        throw new UnsupportedOperationException("LivingEntityBridge#attack");
    }

    /** {@code LivingEntity#knockback}: away from the direction, less the entity's resistance. */
    @MainThread
    default void knockback(double strength, double directionX, double directionZ) {
        throw new UnsupportedOperationException("LivingEntityBridge#knockback");
    }

    /** Whether it lies in a bed or sleeps as a mob does (racy snapshot). */
    @AnyThread
    default boolean isSleeping() {
        throw new UnsupportedOperationException("LivingEntityBridge#isSleeping");
    }

    /** Whether it is on a ladder, a vine or a mod's climbable block, which the game asks now. */
    @MainThread
    default boolean isClimbing() {
        throw new UnsupportedOperationException("LivingEntityBridge#isClimbing");
    }

    /** Whether it spins with a riptide trident (racy snapshot). */
    @AnyThread
    default boolean isRiptiding() {
        throw new UnsupportedOperationException("LivingEntityBridge#isRiptiding");
    }

    /**
     * Whether a pig or a strider wears a saddle; {@code false} for any other entity, a horse
     * included ({@link HorseBridge#inventory()}).
     */
    @AnyThread
    default boolean isSaddled() {
        throw new UnsupportedOperationException("LivingEntityBridge#isSaddled");
    }

    /**
     * Puts a saddle on a pig or a strider or takes it off; no item is made or used, and nothing
     * happens to any other entity.
     */
    @MainThread
    default void setSaddled(boolean saddled) {
        throw new UnsupportedOperationException("LivingEntityBridge#setSaddled");
    }

    // --- ADR-071 "Mob data": silent defaults, so that a wrapper never fails for a missing part ---

    /**
     * What a slime has beyond a mob; present exactly when the entity's game class is the game's
     * {@code Slime} or a subclass. Like {@link #raider()} it is fixed per game class, so it is
     * present for a slime that is gone too, and may be kept. The same holds for the four below.
     */
    @AnyThread
    default java.util.Optional<SlimeBridge> slime() {
        return java.util.Optional.empty();
    }

    /** What a sheep has; present exactly for the game's {@code Sheep}, see {@link #slime()}. */
    @AnyThread
    default java.util.Optional<SheepBridge> sheep() {
        return java.util.Optional.empty();
    }

    /** What a shulker has; present exactly for the game's {@code Shulker}, see {@link #slime()}. */
    @AnyThread
    default java.util.Optional<ShulkerBridge> shulker() {
        return java.util.Optional.empty();
    }

    /**
     * What a piglin has; present exactly for the game's {@code AbstractPiglin}, so for a brute too,
     * see {@link #slime()}.
     */
    @AnyThread
    default java.util.Optional<PiglinBridge> piglin() {
        return java.util.Optional.empty();
    }

    /** What the dragon has; present exactly for the game's {@code EnderDragon}. */
    @AnyThread
    default java.util.Optional<EnderDragonBridge> enderDragon() {
        return java.util.Optional.empty();
    }

    /**
     * The items a mob carries beside its equipment ({@code InventoryCarrier}: a piglin, a pillager,
     * a villager or trader, an allay, a mod's mob); empty for every other entity. Fixed per game
     * class and may be kept.
     *
     * <p>The view stands for the mob, as that of {@link HorseBridge#inventory()}: every operation
     * asks the live mob for its container, two views are equal exactly when they are of the same
     * mob, and {@link InventoryBridge#holderEntity} is the mob. When it is gone the size is 0,
     * reads are empty and {@link InventoryBridge#clear} does nothing, but {@link
     * InventoryBridge#set} throws {@link IllegalStateException}. While it is dead but still there
     * {@code set} throws for a stack that is not empty: what is added then would be lost.
     *
     * <p>It cannot be shown: {@link PlayerBridge#open} answers {@code false} for it, as for a
     * horse's. The game's container is valid for ever, so a window over it would outlive the mob
     * and give out items that are saved with the mob too.
     */
    @AnyThread
    default java.util.Optional<InventoryBridge> carriedInventory() {
        return java.util.Optional.empty();
    }

    /** How many arrows stick in the body (racy snapshot). */
    @AnyThread
    default int arrowsInBody() {
        return 0;
    }

    /**
     * Sets {@link #arrowsInBody()}; less than 0 is taken as 0. The binding throws first, as Paper.
     *
     * @param ask whether {@link CombatHooks#bodyArrows()} is asked, once, and may refuse or change
     *     it. With {@code false}, which is what Bukkit's method without the flag means, the count
     *     is written and nobody is asked
     */
    @MainThread
    default void setArrowsInBody(int count, boolean ask) {}

    // --- ADR-072: silent defaults, so that a call without an implementation does no harm ---------

    /**
     * What a mob has; present exactly when the entity's game class is the game's {@code Mob} or a
     * subclass. Fixed per game class and may be kept, see {@link #slime()}.
     */
    @AnyThread
    default java.util.Optional<MobBridge> mob() {
        return java.util.Optional.empty();
    }

    /** The item use that is going on (racy snapshot); empty when it uses none. */
    @AnyThread
    default java.util.Optional<ItemUse> itemUse() {
        return java.util.Optional.empty();
    }

    /** Whether it blocks with a shield, which needs some ticks after raising it (racy snapshot). */
    @AnyThread
    default boolean isBlocking() {
        return false;
    }

    /** Starts to use the item in a hand, as the game does after a click; mods are asked. */
    @MainThread
    default void startUsingItem(boolean offHand) {}

    /** Ends the use without its effect: nothing is eaten and no arrow flies. */
    @MainThread
    default void stopUsingItem() {}

    /** Ends the use with its effect, as if its time were over; mods and plugins are asked. */
    @MainThread
    default void finishUsingItem() {}

    /** Sets {@link ItemUse#remainingTicks}; does nothing while no item is used. */
    @MainThread
    default void setItemUseRemaining(int ticks) {}

    /** Where the body points, in degrees (racy snapshot). */
    @AnyThread
    default float bodyYaw() {
        return 0;
    }

    /** Turns the body; the game turns it back to the head within a few ticks. */
    @MainThread
    default void setBodyYaw(float yaw) {}

    /** Whether it wants to jump (racy snapshot). */
    @AnyThread
    default boolean isJumping() {
        return false;
    }

    /** Sets {@link #isJumping()}; a mob jumps once, and a player's client overrules it. */
    @MainThread
    default void setJumping(boolean jumping) {}

    /** Whether plugins let it be pushed and hit (racy snapshot). True unless one forbade it. */
    @AnyThread
    default boolean isCollidable() {
        return true;
    }

    /**
     * Sets {@link #isCollidable()}. With {@code false} it neither pushes nor is pushed, and shots
     * and clicks pass through it, except with the entities of {@link #collisionExemptions()}. With
     * {@code true} the game, the teams and the mod decide as ever. Not saved, as on Paper, and it
     * acts only while plugins run.
     */
    @MainThread
    default void setCollidable(boolean collidable) {}

    /**
     * The entities for which the opposite of {@link #isCollidable()} holds, a copy. They count for
     * pushing only.
     */
    @AnyThread
    default java.util.Set<java.util.UUID> collisionExemptions() {
        return java.util.Set.of();
    }

    @MainThread
    default void setCollisionExemptions(java.util.Set<java.util.UUID> entities) {}

    /** Shows every player who sees it the animation of a hurt entity, and the entity itself. */
    @MainThread
    default void playHurtAnimation(float yaw) {}

    /** Whether it does not drown; the game asks the entity. */
    @MainThread
    default boolean breathesUnderWater() {
        return false;
    }

    /**
     * Wears down what is in a slot, as a blow does: mods, enchantments and {@code
     * PlayerItemDamageEvent} are asked, and it may break with the sound and animation of it.
     */
    @MainThread
    default void damageEquipment(EquipmentSlotKind slot, int amount) {}

    /**
     * As {@link #damageEquipment} for a stack that is in no slot.
     *
     * @return the worn stack; an empty one when it broke
     */
    @MainThread
    default ItemSnapshot damageItem(ItemSnapshot stack, int amount) {
        return stack;
    }

    /**
     * Makes a projectile as if this entity had shot or thrown it: at its eyes, in the direction it
     * looks, with the speed and spread the game gives the type, and with the entity as shooter. It
     * is not in the world yet and nothing was asked: {@link WorldBridge#addEntity} does both.
     *
     * @param typeKey an entity type of the game that is a projectile
     * @return the projectile; empty for any other type and for an entity that is gone
     */
    @MainThread
    default java.util.Optional<EntityBridge> createProjectile(String typeKey) {
        return java.util.Optional.empty();
    }

    // --- ADR-072 Amendment A: one view per kind, present exactly for the game's class and its
    // subclasses, a mod's included. Fixed per game class and may be kept, like raider(). ---------

    /** For the game's {@code ArmorStand}. */
    @AnyThread
    default java.util.Optional<ArmorStandBridge> armorStand() {
        return java.util.Optional.empty();
    }

    /** For the game's {@code EnderMan}. */
    @AnyThread
    default java.util.Optional<EndermanBridge> enderman() {
        return java.util.Optional.empty();
    }

    /** For the game's {@code Creeper}. */
    @AnyThread
    default java.util.Optional<CreeperBridge> creeper() {
        return java.util.Optional.empty();
    }

    /** For the game's {@code NeutralMob}. */
    @AnyThread
    default java.util.Optional<NeutralMobBridge> neutralMob() {
        return java.util.Optional.empty();
    }

    /** For the game's {@code Warden}. */
    @AnyThread
    default java.util.Optional<WardenBridge> warden() {
        return java.util.Optional.empty();
    }

    /** For the game's {@code WitherBoss}. */
    @AnyThread
    default java.util.Optional<WitherBridge> wither() {
        return java.util.Optional.empty();
    }

    /** For the game's {@code Zombie}; this is what makes an entity a zombie for the binding. */
    @AnyThread
    default java.util.Optional<ZombieBridge> zombie() {
        return java.util.Optional.empty();
    }
}
