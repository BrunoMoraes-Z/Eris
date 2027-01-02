// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * An entity in a world. Identity is the {@link #uuid()}, never a game object: the game replaces the
 * object of a non-player entity when it changes dimension and a player's on respawn, so an
 * implementation holds the UUID and resolves the live object on each call (the {@code McPlayer}
 * pattern). Once the entity is gone every read returns its last-known neutral value or {@code
 * false}, every mutation is a no-op and {@link #nativeHandle()} is {@code null}.
 *
 * <p>Thread contract (ADR-009). Methods marked {@link AnyThread} are <em>racy snapshots</em>, the
 * same guarantee Paper gives for unguarded getters: they never throw, never block, never touch a
 * structure the game does not itself read from other threads, and may be one tick stale or see a
 * torn pair of fields. Collection reads (passengers, entities of a world or chunk) are the same
 * kind of snapshot, served off-thread from a mirror. Methods marked {@link MainThread} must only be
 * called on the server thread; the platform fails fast with {@code
 * IllegalStateException("Asynchronous <operation>!")} (the text Paper uses) instead of corrupting
 * game state.
 */
public interface EntityBridge {

    /** The entity's stable identity. */
    @AnyThread
    UUID uuid();

    /**
     * Keeps the plugin wrapper of this entity alive as long as the game entity (ADR-059 decision 8,
     * Paper's {@code Entity.bukkitEntity}): the game object holds a strong reference to {@code
     * wrapper}, and follows the entity to the new object of a dimension change. The platform never
     * reads, saves or syncs it. A no-op when the entity is gone and for a machine.
     *
     * <p>A player's wrapper is held by the binding itself and is given here only to be told about
     * the new object of a respawn ({@link RetainedWrapper#heldBy}, ADR-009 Amendment J). The
     * platform lets go of it when the player leaves.
     */
    @AnyThread
    void retainWrapper(Object wrapper);

    /**
     * The per-world-session numeric id (Bukkit {@code getEntityId}); not stable across restarts.
     */
    @AnyThread
    int entityId();

    /**
     * The entity type's registry key, for example {@code minecraft:zombie} or {@code
     * create:contraption} (ADR-015: modded content is addressed by key, never by an enum).
     */
    @AnyThread
    String typeKey();

    /** Where the entity is now (racy snapshot). */
    @AnyThread
    LocationRecord location();

    /** The entity's velocity in blocks per tick (racy snapshot). */
    @AnyThread
    Vec3d velocity();

    /** Sets the velocity. */
    @MainThread
    void setVelocity(Vec3d velocity);

    /**
     * The dimension key of the entity's world (racy snapshot; same as {@code
     * location().worldKey()}).
     */
    @AnyThread
    String worldKey();

    /** The entity's world, or empty when the entity is gone. */
    @AnyThread
    Optional<WorldBridge> world();

    /** Whether the entity exists and is not removed or dead (racy snapshot). */
    @AnyThread
    boolean isAlive();

    /** The custom name as legacy-formatted text, or empty when none (racy snapshot). */
    @AnyThread
    Optional<String> customName();

    /** Sets or clears ({@code null}) the custom name from legacy-formatted text. */
    @MainThread
    void setCustomName(String legacyText);

    /**
     * Removes the entity from the world without death effects or drops. A player is not removed by
     * this call (the binding kicks players instead).
     */
    @MainThread
    void remove();

    /** The entities riding this one, in seat order (racy snapshot). */
    @AnyThread
    List<EntityBridge> passengers();

    /** The entity this one rides, if any (racy snapshot). */
    @AnyThread
    Optional<EntityBridge> vehicle();

    /**
     * Moves the entity now. Performs only the movement: it fires no teleport hook and no NeoForge
     * teleport event, because the binding already fired the Bukkit event that authorised it and a
     * second event would reach plugins twice. The platform suppresses its own hooks for the
     * duration of the call (a flag confined to the main thread).
     *
     * @return {@code false} when the move was refused: entity removed or dead, passengers or
     *     vehicle rules violated (as Paper's {@code CraftEntity#teleport}), or the world is not
     *     loaded
     */
    @MainThread
    boolean teleport(TeleportRequest request);

    /**
     * Moves the entity once the destination chunk is available, without blocking the server thread.
     * Callable from any thread; the work runs on the server thread, the chunk is loaded through the
     * same asynchronous path as {@link WorldBridge#chunkAsync}, and the future completes on the
     * server thread with the outcome of {@link #teleport}. It completes {@code false} (never
     * exceptionally, never hangs) when the entity or the destination world is gone before the move,
     * or the server is stopping (ADR-009).
     */
    @AnyThread
    CompletableFuture<Boolean> teleportAsync(TeleportRequest request);

    /** Remaining ticks of fire, 0 or less when not burning (racy snapshot). */
    @AnyThread
    int fireTicks();

    /** Sets the ticks of fire; 0 or less puts the fire out. */
    @MainThread
    void setFireTicks(int ticks);

    /** Ticks spent freezing in powder snow (racy snapshot). */
    @AnyThread
    int freezeTicks();

    /** Sets the freeze ticks as given (Paper does not clamp; the binding rejects negatives). */
    @MainThread
    void setFreezeTicks(int ticks);

    /** The freeze ticks at which the entity is fully frozen (racy snapshot). */
    @AnyThread
    int maxFreezeTicks();

    /**
     * The ticks left before the entity may use a portal again ({@code Entity#getPortalCooldown},
     * racy snapshot). Paper's {@code Entity#getPortalCooldown}.
     */
    @AnyThread
    int portalCooldown();

    /** Sets the portal cooldown in ticks as given. */
    @MainThread
    void setPortalCooldown(int ticks);

    /** The distance fallen so far in blocks (racy snapshot). */
    @AnyThread
    float fallDistance();

    /** Sets the distance fallen. */
    @MainThread
    void setFallDistance(float distance);

    /** The height of the eyes above the feet in the entity's current pose (racy snapshot). */
    @AnyThread
    double eyeHeight();

    /** Whether the entity is sneaking (racy snapshot). */
    @AnyThread
    boolean isSneaking();

    /**
     * Makes every passenger dismount.
     *
     * @return {@code true} when there was at least one
     */
    @MainThread
    boolean ejectPassengers();

    /**
     * The owner of an ownable entity ({@code OwnableEntity#getOwnerUUID}: a wolf, a cat, a horse),
     * empty when there is none or the entity is not ownable (racy snapshot, ADR-025). A UUID, not a
     * bridge: the owner may be offline or unloaded.
     */
    @AnyThread
    Optional<UUID> ownerUuid();

    /**
     * Whether the entity is tamed: {@code TamableAnimal#isTame} or {@code AbstractHorse#isTamed};
     * for another tameable ownable animal, whether an owner is present; {@code false} when not
     * {@link #tameable()} (racy snapshot).
     */
    @AnyThread
    boolean tamed();

    /**
     * The shooter of a projectile ({@code Projectile#ownerUUID}), empty when there is none or the
     * entity is not a projectile (racy snapshot).
     */
    @AnyThread
    Optional<UUID> shooterUuid();

    /**
     * Sets the owner; {@code null} clears it. A non-null owner also tames the entity (Paper {@code
     * setOwner}); a no-op when the entity is not ownable.
     */
    @MainThread
    void setOwner(UUID owner);

    /**
     * Sets the tamed state as Paper does: {@code setTame(b, true)} on a {@code TamableAnimal}, and
     * untaming clears the owner there ({@code CraftTameableAnimal#setTamed}, build 133). An {@code
     * AbstractHorse} only flips the flag and keeps its owner ({@code CraftAbstractHorse#setTamed}
     * calls {@code AbstractHorse#setTamed} alone). A no-op when the entity is not {@link
     * #tameable()}.
     */
    @MainThread
    void setTamed(boolean tamed);

    /**
     * Sets the shooter of a projectile; {@code null} clears it. The shooter is resolved to a live
     * entity first, an unknown UUID clears. A no-op for a non-projectile.
     */
    @MainThread
    void setShooter(UUID shooter);

    /**
     * The most specific {@code Mob}-chain level of the entity's game class (ADR-025 decision 3).
     * Immutable per game class, so safe from any thread.
     */
    @AnyThread
    EntityCategory category();

    /**
     * Whether the class carries owner and tame state: a {@code TamableAnimal}, an {@code
     * AbstractHorse}, or another {@code OwnableEntity} that is an animal. Immutable per game class.
     */
    @AnyThread
    boolean tameable();

    /**
     * Whether the entity's game class is a horse, a minecart, a boat or another vehicle (ADR-057
     * section 7, ADR-062). Immutable per game class, so safe from any thread.
     */
    @AnyThread
    EntityKind entityKind();

    /**
     * The live game object (the {@code Entity}), opaque on purpose: {@code bridge-api} must not
     * name Minecraft types. {@code null} when the entity is gone. It can be a different object on
     * the next call (dimension change), so never cache it. Only {@code versions/*}{@code /platform}
     * and {@code versions/*}{@code /craftbukkit} may call it (ADR-012, roadmap G3); the facade's
     * {@code CraftEntity#getHandle()} resolves it on each call. Off the server thread a wrapper
     * answers the object {@link RetainedWrapper#heldBy} gave it last (ADR-009 Amendment J).
     */
    @MainThread
    Object nativeHandle();

    /**
     * Whether the entity is leashed ({@code Leashable#isLeashed}); {@code false} when it is not
     * {@code Leashable}, which includes a mod entity that does not implement the vanilla interface
     * (racy snapshot). Paper: false right after a load until the leash resolves.
     */
    @AnyThread
    boolean leashed();

    /**
     * The leash holder, empty when not leashed or not {@code Leashable} (racy snapshot). A fence
     * holder is the bridge of its leash knot entity.
     */
    @AnyThread
    Optional<EntityBridge> leashHolder();

    /**
     * Paper's {@code PaperLeashable#setLeashHolder} (ADR-027): not leashable gives {@code false};
     * {@code null} drops the leash silently (no drop item) and answers whether it was leashed; a
     * holder that is not alive gives {@code false}; otherwise the entity is unleashed silently and
     * leashed to the holder, answering {@code true}. No {@code canBeLeashed}, type, world or
     * distance check, and no Bukkit event, as on Paper. Because it returns a value it throws {@code
     * IllegalStateException("Asynchronous leash!")} off the server thread instead of queueing.
     */
    @MainThread
    boolean setLeashHolder(EntityBridge holder);

    /**
     * The dispenser that fired a projectile, empty for a non-projectile and for a projectile whose
     * owner is an entity (racy snapshot). Not persisted: gone after a chunk reload, as on Paper.
     * {@link #setShooter(UUID)} clears it.
     */
    @AnyThread
    Optional<BlockRef> shooterBlock();

    /**
     * The living entity behind primed TNT ({@code PrimedTnt#getOwner}, subclasses included), which
     * Paper's {@code TNTPrimed#getSource} answers: whoever lit it, or whoever was behind the
     * explosion that set it off. Empty when nobody was (redstone, a dispenser, {@code /summon}),
     * after a chunk reload (the game does not save it) and for any other entity (racy snapshot,
     * ADR-039 section 5).
     *
     * <p>Two exceptions to the rules of this type, both needed because the answer is read during
     * the explosion:
     *
     * <ul>
     *   <li>It still answers for TNT that is <em>removed</em>, while the game object exists: the
     *       game discards primed TNT before it explodes.
     *   <li>The result may be gone too. A player who left is still answered, as a {@link
     *       PlayerBridge} with the right {@link #uuid()}; asking must not register that player as
     *       online again.
     * </ul>
     *
     * <p>The default is empty, so that a bridge without TNT compiles; the platform must override
     * it, or protection plugins treat a member's own TNT as a stranger's.
     */
    @AnyThread
    default Optional<EntityBridge> primedBy() {
        return Optional.empty();
    }

    /**
     * The data plugins stored on this entity (Bukkit's {@code PersistentDataContainer}, ADR-019):
     * one compound of {@code namespace:key} to value as uncompressed binary NBT with an empty root
     * name. A zero-length array when there is none. The caller owns the array (racy snapshot).
     *
     * <p>Unlike the other reads it still answers for an entity that is dead, removed or not in the
     * world yet, while the game object exists. After that it is empty.
     */
    @AnyThread
    byte[] persistentData();

    /**
     * Replaces the data of {@link #persistentData()}, in the same form; a zero-length array or an
     * empty compound clears it. It is saved with the entity, and a player keeps it through a
     * respawn. The array is not kept. Like the read it works on an entity that is dead, removed or
     * not in the world yet; a no-op once the game object is gone.
     *
     * <p>This replaces every plugin's entries, so a caller that changes one of them reads, changes
     * and writes in a single step on the server thread.
     *
     * @throws IllegalArgumentException when the bytes are null or not one valid compound; nothing
     *     changes then
     */
    @MainThread
    void setPersistentData(byte[] nbt);

    /**
     * What a lightning bolt has beyond an entity (ADR-050), empty for every other entity (racy
     * snapshot). Like {@link #primedBy()} it answers while the game object exists, a removed or
     * refused bolt included. Nothing holds a refused bolt, so a caller that needs the answer later
     * reads it when it gets the bolt.
     */
    @AnyThread
    default Optional<LightningInfo> lightning() {
        return Optional.empty();
    }

    // --- ADR-051: the defaults throw until the platform implements them, then they go ---------

    /**
     * Whether the game has added the entity to a world and not removed it since ({@code
     * Entity#isAddedToLevel}, racy snapshot). False for an entity that is still being spawned, one
     * whose spawn was refused and one that is gone; {@link #isAlive()} does not tell these apart.
     */
    @AnyThread
    default boolean isInWorld() {
        throw new UnsupportedOperationException("EntityBridge#isInWorld");
    }

    /**
     * Makes this entity ride {@code vehicle} through the game's own {@code Entity#startRiding}, so
     * a mod's {@code EntityMountEvent} may refuse it, also with {@code force}. An entity that rides
     * something else leaves it first. Neither side has to be in a world yet: whether a plugin may
     * mount such an entity is the binding's decision.
     *
     * @param force skip the game's own conditions (sneaking, boarding cooldown, free seats)
     * @return {@code false} when either entity is gone, they are in different worlds (the game does
     *     not check that, Paper does), it already rides {@code vehicle}, or the game or a mod
     *     refuses
     */
    @MainThread
    default boolean startRiding(EntityBridge vehicle, boolean force) {
        throw new UnsupportedOperationException("EntityBridge#startRiding");
    }

    /**
     * Makes this entity leave its vehicle ({@code Entity#stopRiding}); a no-op when it rides
     * nothing or is gone. A mod may refuse the dismount: {@link #vehicle()} tells.
     */
    @MainThread
    default void stopRiding() {
        throw new UnsupportedOperationException("EntityBridge#stopRiding");
    }

    /**
     * The loot table and seed of a {@code Mob} or of a container entity (a chest or hopper
     * minecart, a chest boat, a mod's {@code ContainerEntity}); empty when the entity is gone or
     * has none of the two. A mob answers the table it will really drop, its type's own when no
     * other was set; a container entity a null table when no loot is pending. The seed is the
     * stored one, also without a table. Reading never rolls the loot.
     */
    @MainThread
    default Optional<BlockLoot> loot() {
        throw new UnsupportedOperationException("EntityBridge#loot");
    }

    /**
     * Sets the loot table and leaves the seed alone. {@code null} gives a mob its type's own table
     * back and a container entity no pending loot. The table need not exist, as on Paper.
     *
     * <p>A table is refused on a container entity that holds items: the game saves the table or the
     * items, never both, so the items would be lost. Paper patches the game to save both.
     *
     * @return {@code false} when nothing changed: refused as above, or {@link #loot()} is empty
     * @throws IllegalArgumentException when the key is not a valid resource location
     */
    @MainThread
    default boolean setLootTable(String key) {
        throw new UnsupportedOperationException("EntityBridge#setLootTable");
    }

    /**
     * Sets the loot seed alone; a no-op when {@link #loot()} is empty. It is separate from {@link
     * #setLootTable} because writing back the table a mob answers would fix it: a sheep that is
     * sheared or dyed later would keep the old one.
     */
    @MainThread
    default void setLootSeed(long seed) {
        throw new UnsupportedOperationException("EntityBridge#setLootSeed");
    }

    /**
     * Where the entity was first added to a world, players included; empty while it is not in a
     * world yet, for one added while no plugins ran and not loaded since, and when it is gone (racy
     * snapshot). Kept through saves and dimension changes.
     */
    @AnyThread
    default Optional<EntityOrigin> origin() {
        throw new UnsupportedOperationException("EntityBridge#origin");
    }

    // --- ADR-057 section 8: the defaults throw until the platform implements them -------------

    /**
     * What a minecart has beyond an entity; present exactly when {@link #entityKind()} is {@link
     * EntityKind#MINECART}. That is fixed per game class, so it is present for a cart that is gone
     * too, and the result may be kept: it resolves the live cart on each call.
     */
    @AnyThread
    default Optional<MinecartBridge> minecart() {
        throw new UnsupportedOperationException("EntityBridge#minecart");
    }

    /**
     * What a horse has beyond a living entity; present exactly when {@link #entityKind()} is {@link
     * EntityKind#HORSE} or {@link EntityKind#HORSE_RELATIVE}. Like {@link #minecart()} it is fixed
     * per game class and may be kept.
     */
    @AnyThread
    default Optional<HorseBridge> horse() {
        throw new UnsupportedOperationException("EntityBridge#horse");
    }

    // --- ADR-062: the defaults throw until the platform implements them ------------------------

    /**
     * What a boat has beyond an entity; present exactly when {@link #entityKind()} is {@link
     * EntityKind#BOAT} or {@link EntityKind#CHEST_BOAT}. Like {@link #minecart()} it is fixed per
     * game class and may be kept.
     */
    @AnyThread
    default Optional<BoatBridge> boat() {
        throw new UnsupportedOperationException("EntityBridge#boat");
    }

    /**
     * The inventory of an entity that is itself a container of the game ({@code ContainerEntity}: a
     * chest or hopper minecart, a chest boat, a mod's subclass); empty for every other entity,
     * horses included ({@link HorseBridge}). Fixed per game class and may be kept.
     *
     * <p>It stands for the entity: every operation asks the live one, because an entity that
     * changes dimension or is loaded again is a new container. When it is gone the size is 0, reads
     * are empty and {@link InventoryBridge#clear} does nothing, but {@link InventoryBridge#set}
     * throws {@link IllegalStateException}: a write that is silently dropped loses the item. Two
     * views are equal exactly when they are of the same entity. Pending loot is generated by the
     * same operations as for a chest.
     */
    @AnyThread
    default Optional<InventoryBridge> containerInventory() {
        throw new UnsupportedOperationException("EntityBridge#containerInventory");
    }

    // --- ADR-066: the defaults throw until the platform implements them ------------------------

    /**
     * The entity's collision box now (racy snapshot). An entity that is gone answers its last box
     * while the game object exists, and an empty box at the origin after that.
     */
    @AnyThread
    default Box3d boundingBox() {
        throw new UnsupportedOperationException("EntityBridge#boundingBox");
    }

    /** The width of the entity's current dimensions, which its box may differ from. */
    @AnyThread
    default double width() {
        throw new UnsupportedOperationException("EntityBridge#width");
    }

    /** The height of the entity's current dimensions, see {@link #width()}. */
    @AnyThread
    default double height() {
        throw new UnsupportedOperationException("EntityBridge#height");
    }

    /** Whether it stands on something; for an arrow, whether it is stuck in a block. */
    @AnyThread
    default boolean isOnGround() {
        throw new UnsupportedOperationException("EntityBridge#isOnGround");
    }

    /** {@code Entity#isInWater}, as of the entity's last tick (racy snapshot). */
    @AnyThread
    default boolean isInWater() {
        throw new UnsupportedOperationException("EntityBridge#isInWater");
    }

    /** {@code Entity#isUnderWater}: the eyes too (racy snapshot). */
    @AnyThread
    default boolean isUnderWater() {
        throw new UnsupportedOperationException("EntityBridge#isUnderWater");
    }

    /** {@code Entity#isInLava}, as of the entity's last tick (racy snapshot). */
    @AnyThread
    default boolean isInLava() {
        throw new UnsupportedOperationException("EntityBridge#isInLava");
    }

    /**
     * The direction the entity faces, normally one of the four horizontal sides (racy snapshot).
     */
    @AnyThread
    default BlockSide facing() {
        throw new UnsupportedOperationException("EntityBridge#facing");
    }

    /** Ticks since the entity was loaded, {@code Entity#tickCount} (racy snapshot). */
    @AnyThread
    default int ticksLived() {
        throw new UnsupportedOperationException("EntityBridge#ticksLived");
    }

    /**
     * Sets {@code Entity#tickCount} alone. The despawn age of a dropped item and the fall time of a
     * falling block are other numbers and stay.
     */
    @MainThread
    default void setTicksLived(int ticks) {
        throw new UnsupportedOperationException("EntityBridge#setTicksLived");
    }

    /** Whether a state is on, with the exceptions named in {@link EntityFlag} (racy snapshot). */
    @AnyThread
    default boolean flag(EntityFlag flag) {
        throw new UnsupportedOperationException("EntityBridge#flag");
    }

    /** Switches a state through the game's own setter, so clients see it. */
    @MainThread
    default void setFlag(EntityFlag flag, boolean on) {
        throw new UnsupportedOperationException("EntityBridge#setFlag");
    }

    /**
     * Sets what {@link #isSneaking()} answers ({@code Entity#setShiftKeyDown}). A player's client
     * overrules it with its next input.
     */
    @MainThread
    default void setSneaking(boolean sneaking) {
        throw new UnsupportedOperationException("EntityBridge#setSneaking");
    }

    /**
     * The scoreboard tags, a copy. Main thread only: the game keeps them in a plain set it saves
     * and the {@code /tag} command changes.
     */
    @MainThread
    default java.util.Set<String> scoreboardTags() {
        throw new UnsupportedOperationException("EntityBridge#scoreboardTags");
    }

    /** Adds a tag; {@code false} when it is there already or the entity has the game's 1024. */
    @MainThread
    default boolean addScoreboardTag(String tag) {
        throw new UnsupportedOperationException("EntityBridge#addScoreboardTag");
    }

    /** Removes a tag; {@code false} when it is not there. */
    @MainThread
    default boolean removeScoreboardTag(String tag) {
        throw new UnsupportedOperationException("EntityBridge#removeScoreboardTag");
    }

    // --- ADR-065: the default throws until the platform implements it -------------------------

    /**
     * What an area effect cloud has beyond an entity; empty for any other entity. Like {@link
     * #minecart()} it is fixed per game class and may be kept.
     */
    @AnyThread
    default Optional<AreaEffectCloudBridge> areaEffectCloud() {
        throw new UnsupportedOperationException("EntityBridge#areaEffectCloud");
    }

    // --- members read in fired events: the defaults throw until the platform implements them ---

    /**
     * The potion of an arrow (Bukkit {@code Arrow}); empty for any other entity and for an arrow
     * that is gone. An arrow without a potion answers {@link CloudPotion#EMPTY}.
     */
    @AnyThread
    default Optional<CloudPotion> arrowPotion() {
        throw new UnsupportedOperationException("EntityBridge#arrowPotion");
    }

    /**
     * Replaces the base potion, the colour and the custom effects of an arrow; does nothing to any
     * other entity.
     *
     * @throws IllegalArgumentException when the game has no such potion or effect; nothing changes
     */
    @MainThread
    default void setArrowPotion(CloudPotion potion) {
        throw new UnsupportedOperationException("EntityBridge#setArrowPotion");
    }

    /** The colour an arrow is drawn with, ARGB; -1 when it has none, is not an arrow or is gone. */
    @AnyThread
    default int arrowColor() {
        throw new UnsupportedOperationException("EntityBridge#arrowColor");
    }

    /**
     * Whether a falling block leaves an item when it cannot be placed (Bukkit {@code
     * FallingBlock#getDropItem}); {@code false} for any other entity.
     */
    @AnyThread
    default boolean dropsItem() {
        throw new UnsupportedOperationException("EntityBridge#dropsItem");
    }

    /** Sets {@link #dropsItem()}; does nothing to any other entity. */
    @MainThread
    default void setDropsItem(boolean drops) {
        throw new UnsupportedOperationException("EntityBridge#setDropsItem");
    }

    // --- ADR-070 Amendment A -----------------------------------------------------------------

    /**
     * What a raider has beyond a monster; present exactly when the entity's game class is the
     * game's {@code Raider} or a subclass, a mod's included. This is what makes an entity a raider
     * for the binding. Like {@link #minecart()} it is fixed per game class, so it is present for a
     * raider that is gone too, and may be kept.
     */
    @AnyThread
    default Optional<RaiderBridge> raider() {
        return Optional.empty();
    }

    // --- ADR-071 "Mob data" --------------------------------------------------------------------

    /**
     * What an experience orb has beyond an entity; present exactly when the entity's game class is
     * the game's {@code ExperienceOrb} or a subclass. Like {@link #raider()} it is fixed per game
     * class, so it is present for an orb that is gone too, and may be kept.
     */
    @AnyThread
    default Optional<ExperienceOrbBridge> experienceOrb() {
        return Optional.empty();
    }

    // --- ADR-072: silent defaults, so that a call without an implementation does no harm ---------

    /** Whether the entity is invisible now, by an effect or by itself (racy snapshot). */
    @AnyThread
    default boolean isInvisible() {
        return false;
    }

    /**
     * Makes the entity invisible. It then stays so when the game or a mod would show it again, for
     * example when an effect ends, until a plugin sets {@code false}; the game's own state holds
     * from then on. It is saved with the entity under Paper's key, only when {@code true}, and
     * keeps the entity invisible only while plugins run.
     */
    @MainThread
    default void setInvisible(boolean invisible) {}

    /** Whether plugins let the entity be saved (racy snapshot). True unless one forbade it. */
    @AnyThread
    default boolean isPersistent() {
        return true;
    }

    /**
     * Sets {@link #isPersistent()}. With {@code false} the entity is not written when its chunk is
     * saved, so it is gone after an unload or a restart, also when no plugin runs at the last save.
     * With {@code true} the game and the mod decide as ever: an entity they do not save is not
     * saved. Nothing happens to a player. The state is kept with a copy of the entity, for example
     * after a change of dimension.
     */
    @MainThread
    default void setPersistent(boolean persistent) {}

    /** Whether players see it who have no rule of their own for it (racy snapshot). */
    @AnyThread
    default boolean isVisibleByDefault() {
        return true;
    }

    /**
     * Sets {@link #isVisibleByDefault()}. With {@code false} only players to whom it was shown with
     * {@link PlayerBridge#setCanSeeEntity} are told about it. It is saved under Paper's key, only
     * when {@code false}, and hides the entity only while plugins run.
     */
    @MainThread
    default void setVisibleByDefault(boolean visible) {}

    /**
     * Why it first came into a world. Empty when it came while no plugin ran, or before Eris wrote
     * it down. The spawner's position is not saved, so after a restart only the reason is there.
     */
    @AnyThread
    default Optional<SpawnSource> spawnSource() {
        return Optional.empty();
    }

    /**
     * Sets {@link #spawnSource()}, for an entity a plugin makes: called before {@link
     * WorldBridge#addEntity}, with the reason the plugin gave as the lower-case name of Bukkit's
     * constant. The game's own reason does not replace it.
     */
    @MainThread
    default void setSpawnSource(SpawnSource source) {}

    /**
     * The game's spawn category of the entity's type, in lower case as {@code MobCategory} names
     * it, such as {@code monster} or {@code water_ambient}. A mod may add its own. Fixed per type.
     */
    @AnyThread
    default String spawnCategory() {
        return "misc";
    }

    /** What the entity stands in. Server thread: the answer reads the blocks and the weather. */
    @MainThread
    default Wetness wetness() {
        return Wetness.DRY;
    }

    /** The enum name of its pose, as in {@link PoseChange} (racy snapshot). */
    @AnyThread
    default String pose() {
        return "STANDING";
    }

    /** Whether it looks as if it burned, without being on fire (racy snapshot). */
    @AnyThread
    default boolean hasVisualFire() {
        return false;
    }

    @MainThread
    default void setVisualFire(boolean fire) {}

    /**
     * Whether the entity would touch a block or another solid entity if it had this box; itself and
     * what it rides do not count.
     */
    @MainThread
    default boolean collidesIn(Box3d box) {
        return false;
    }

    /** The players whose clients know the entity now; a player is not in its own list. */
    @MainThread
    default List<PlayerBridge> trackedBy() {
        return List.of();
    }

    /** Sends an entity event to every player who sees it, and to itself when it is a player. */
    @MainThread
    default void broadcastEvent(int event) {}

    // --- ADR-072 Amendment A: one view per kind, present exactly for the game's class and its
    // subclasses, a mod's included. Fixed per game class and may be kept, like raider(). ---------

    /** For the game's {@code AbstractArrow}: arrows, spectral arrows, tridents, a mod's. */
    @AnyThread
    default Optional<ArrowBridge> arrow() {
        return Optional.empty();
    }

    /** For the game's {@code ThrownTrident}; {@link #arrow()} is there too. */
    @AnyThread
    default Optional<TridentBridge> trident() {
        return Optional.empty();
    }

    /** For the game's {@code FallingBlockEntity}. */
    @AnyThread
    default Optional<FallingBlockBridge> fallingBlock() {
        return Optional.empty();
    }

    /** For the game's {@code ItemEntity}. */
    @AnyThread
    default Optional<DroppedItemBridge> droppedItem() {
        return Optional.empty();
    }

    /** For the game's {@code FireworkRocketEntity}. */
    @AnyThread
    default Optional<FireworkBridge> firework() {
        return Optional.empty();
    }

    /** For the game's {@code PrimedTnt}. */
    @AnyThread
    default Optional<PrimedTntBridge> primedTnt() {
        return Optional.empty();
    }

    /**
     * The key of a painting's picture; empty for any other entity and for a picture without a key.
     * A mod's or data pack's picture is no Bukkit constant.
     */
    @AnyThread
    default Optional<String> paintingVariant() {
        return Optional.empty();
    }

    /**
     * Changes a painting's picture.
     *
     * @param force whether it is kept where it does not fit; otherwise it is then changed back
     * @return whether the picture is the wanted one now; {@code false} for an unknown key and for
     *     any other entity
     */
    @MainThread
    default boolean changePaintingVariant(String key, boolean force) {
        return false;
    }
}
