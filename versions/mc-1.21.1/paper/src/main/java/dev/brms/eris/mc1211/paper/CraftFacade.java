// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * The seam between the Minecraft-free Paper binding and the CraftBukkit facade (ADR-012). The
 * binding finds an implementation with {@code ServiceLoader} on the facade loader, only when the
 * platform activated the facade (at least one plugin holds the NMS grant); otherwise {@link
 * ErisObjects} creates the plain {@code Eris*} classes and this type is never loaded.
 *
 * <p>Every Bukkit object the facade replaces is created here, through the single factory of roadmap
 * guard-rail G2, so there is still exactly one wrapper per live player, world and entity.
 *
 * <p>ADR-012 change (M2): a facade player is no longer an {@link ErisPlayer}. Java has single
 * inheritance and the facade needs {@code CraftEntity}, {@code CraftLivingEntity} and {@code
 * CraftPlayer} to be one chain, so the facade classes forward to an Eris object they own and tell
 * it (through {@code ErisEntity#adoptedBy}) which object plugins see.
 */
public interface CraftFacade {

    /**
     * Creates the server singleton. Called once, before any plugin loads.
     *
     * @param bridge the game contract
     * @param serverHandle the live {@code MinecraftServer}, opaque to this module
     * @return the server; its class must extend {@link ErisServer} and be public
     */
    ErisServer newServer(GameBridge bridge, Object serverHandle);

    /**
     * Creates the wrapper of a player who joined.
     *
     * @param server the server returned by {@link #newServer}
     * @param player the bridge player
     * @return the wrapper, a public class
     */
    Player newPlayer(ErisServer server, PlayerBridge player);

    /**
     * Creates the wrapper of a world, once per dimension key.
     *
     * @return the world; its class must extend {@link ErisWorld} and be public
     */
    ErisWorld newWorld(ErisServer server, WorldBridge world);

    /** Creates a chunk view; its class must extend {@link ErisChunk} and be public. */
    ErisChunk newChunk(ErisServer server, ChunkBridge chunk);

    /**
     * Creates the wrapper of an entity that is neither living nor a player.
     *
     * @param shape {@link EntityShape#PROJECTILE} or {@link EntityShape#PLAIN}: the wrapper must
     *     implement the same Bukkit interfaces as the plain Eris object of that shape
     */
    Entity newEntity(ErisServer server, EntityBridge entity, EntityShape shape);

    /**
     * Creates the wrapper of a living entity that is not a player.
     *
     * @param shape the interface chain the wrapper must implement ({@code LIVING}, {@code MOB},
     *     {@code CREATURE}, {@code MONSTER}, {@code ANIMALS} or {@code TAMEABLE})
     */
    LivingEntity newLivingEntity(ErisServer server, LivingEntityBridge entity, EntityShape shape);

    /**
     * A wrapper of the given vanilla type for an entity of another key, a mod's subclass of a pig
     * or creeper, which an event demands by type (ADR-050). Not cached.
     */
    default LivingEntity newTypedEntity(
            ErisServer server, LivingEntityBridge entity, String typeKey) {
        return ErisObjects.typed(server, entity, typeKey);
    }

    /** A detached item stack (ADR-020); the facade's {@code CraftItemStack} overrides it. */
    default ErisItemStack newItemStack(
            ErisServer server, dev.brms.eris.bridge.ItemSnapshot snapshot) {
        return new ErisItemStack(server, snapshot) {};
    }

    /** A view of a game stack object, ADR-049 (Paper's {@code asCraftMirror}). */
    default ErisItemStack newItemStackMirror(
            ErisServer server, dev.brms.eris.bridge.LiveStack stack) {
        return new ErisItemStack(server, stack) {};
    }

    /** A dropped item entity (ADR-020); the facade's {@code CraftItem} overrides it. */
    default Entity newItemEntity(ErisServer server, EntityBridge entity) {
        return new ErisItemEntity(server, entity);
    }

    /** A mod's item frame, which the API has no type for (ADR-039); {@code CraftItemFrame}. */
    default Entity newItemFrame(ErisServer server, EntityBridge entity) {
        return new ErisItemFrame(server, entity);
    }

    /** A block-attached entity without an API type (ADR-039); the facade's {@code CraftHanging}. */
    default Entity newHanging(ErisServer server, EntityBridge entity) {
        return new ErisHanging(server, entity);
    }

    /** The block data classes over the facade's {@code CraftBlockData} (ADR-022). */
    default BlockDataClasses blockDataClasses() {
        return new BlockDataClasses(java.lang.invoke.MethodHandles.lookup(), ErisBlockData.class);
    }

    /** A block state snapshot (ADR-022); the facade's {@code CraftBlockState}. */
    default ErisBlockState newBlockState(ErisBlock block, ErisBlockData data, boolean placed) {
        return new ErisBlockState(block, data, placed);
    }

    /**
     * A sign state. The facade's must be a {@code CraftBlockState} that is a {@code Sign}; {@code
     * sign} holds the lines and does the Bukkit work for it.
     */
    default ErisBlockState newSignState(
            ErisBlock block, ErisBlockData data, boolean placed, ErisSign sign) {
        return sign;
    }

    /** A chest state; the facade's is a {@code CraftBlockState} that is a {@code Chest}. */
    default ErisBlockState newChestState(
            ErisBlock block, ErisBlockData data, boolean placed, ErisChest chest) {
        return chest;
    }

    /**
     * The state of another block that can hold a loot table (ADR-022 Amendment E); the facade's is
     * a {@code CraftBlockState} that is a {@code Lootable}.
     */
    default ErisBlockState newLootableState(
            ErisBlock block, ErisBlockData data, boolean placed, ErisLootableState lootable) {
        return lootable;
    }

    /** A hopper state; the facade's is a {@code CraftBlockState} that is a {@code Hopper}. */
    default ErisBlockState newHopperState(
            ErisBlock block, ErisBlockData data, boolean placed, ErisHopper hopper) {
        return hopper;
    }

    /** The holder state of an item transfer end without a typed state (ADR-039). */
    default ErisBlockState newContainerState(
            ErisBlock block, ErisBlockData data, boolean placed, ErisContainerState state) {
        return state;
    }

    /** Both halves of a double chest; the facade's {@code CraftInventoryDoubleChest}. */
    default org.bukkit.inventory.DoubleChestInventory newDoubleChestInventory(
            ErisServer server,
            dev.brms.eris.bridge.InventoryBridge both,
            org.bukkit.inventory.Inventory left,
            org.bukkit.inventory.Inventory right) {
        return new ErisDoubleChestInventory(server, both, left, right);
    }

    /** A container wrapper (ADR-020); the facade's {@code CraftInventory} overrides it. */
    default ErisInventory newInventory(
            ErisServer server,
            dev.brms.eris.bridge.InventoryBridge inventory,
            org.bukkit.inventory.InventoryHolder holder) {
        return new ErisInventory(server, inventory, holder) {};
    }

    /** A player inventory wrapper; the facade's {@code CraftInventoryPlayer} overrides it. */
    default ErisPlayerInventory newPlayerInventory(
            ErisServer server,
            dev.brms.eris.bridge.InventoryBridge inventory,
            org.bukkit.inventory.InventoryHolder holder) {
        return new ErisPlayerInventory(server, inventory, holder) {};
    }

    /**
     * The class {@link #newEntity} or {@link #newLivingEntity} gives an entity of a vanilla type,
     * or null when unknown (a spawn by class is then refused).
     */
    default Class<?> wrapperClass(String typeKey, EntityShape shape, boolean living) {
        return null;
    }

    // --- What only the game objects can do: the bridge has no member for it ---------------------

    /**
     * {@code Entity#startRiding(vehicle, force)} on the live game entities, on the server thread.
     * False when either is gone, they are in different levels, or the game (or a mod) refuses.
     */
    default boolean startRiding(EntityBridge vehicle, EntityBridge passenger, boolean force) {
        throw Unsupported.method("Entity#addPassenger(Entity)");
    }

    /**
     * The loot table and seed of a mob ({@code Mob#getLootTable}, {@code Mob#getLootTableSeed});
     * the table is null when the entity is gone or is not a mob.
     */
    default dev.brms.eris.bridge.BlockLoot mobLoot(LivingEntityBridge mob) {
        throw Unsupported.method("Lootable#getLootTable()");
    }

    /**
     * Whether the game entity is in a level ({@code Entity#isAddedToLevel}), on the server thread.
     */
    default boolean inLevel(EntityBridge entity) {
        throw Unsupported.method("Entity#addPassenger(Entity)");
    }

    /** {@code Entity#stopRiding()} on the live game entity, on the server thread. */
    default void stopRiding(EntityBridge passenger) {
        throw Unsupported.method("Entity#removePassenger(Entity)");
    }
}
