// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;
import java.util.UUID;

/**
 * A connected player. Identity is the UUID, never a game object. A player is a living entity: the
 * entity members (location, teleport, health) come from {@link LivingEntityBridge}.
 */
public interface PlayerBridge extends CommandSenderBridge, LivingEntityBridge {

    /** The player's stable identity. */
    @Override
    @AnyThread
    UUID uuid();

    /**
     * The current game object behind this player, opaque on purpose: {@code bridge-api} must not
     * name Minecraft types. It is the live {@code ServerPlayer} and changes on respawn and
     * dimension change, so never cache it. {@code null} when the player has left.
     *
     * <p>Only {@code versions/*}{@code /platform} (the implementer) and the CraftBukkit layer
     * {@code versions/*}{@code /craftbukkit} may call it; an architecture rule enforces this
     * (ADR-012, roadmap G3).
     */
    @Override
    @MainThread
    Object nativeHandle();

    /** The player's game mode (racy snapshot). */
    @AnyThread
    GameModeKind gameMode();

    /** Changes the game mode through the game's own path, so mods see the change. */
    @MainThread
    void setGameMode(GameModeKind mode);

    /** Food level, 0 to 20 (racy snapshot). */
    @AnyThread
    int foodLevel();

    /** Sets the food level, clamped to 0 to 20. */
    @MainThread
    void setFoodLevel(int level);

    /** Saturation (racy snapshot). */
    @AnyThread
    float saturation();

    /** Sets the saturation, clamped to the food level. */
    @MainThread
    void setSaturation(float saturation);

    /** Whether the player may fly (racy snapshot). */
    @AnyThread
    boolean allowFlight();

    /** Sets whether the player may fly; a player who may not fly stops flying. */
    @MainThread
    void setAllowFlight(boolean allow);

    /** Whether the player is flying (racy snapshot). */
    @AnyThread
    boolean isFlying();

    /** Starts or stops flying; ignored unless {@link #allowFlight()}. */
    @MainThread
    void setFlying(boolean flying);

    /** Disconnects the player with a legacy-formatted reason. */
    @MainThread
    void kick(String legacyReason);

    /** The player's bed or respawn anchor position, if one is set and the world is loaded. */
    @MainThread
    Optional<LocationRecord> respawnPoint();

    /**
     * The player's own inventory: 41 slots in Bukkit's layout (hotbar 0-8, main 9-35, boots,
     * leggings, chestplate, helmet 36-39, off hand 40), the same object on every call.
     */
    @MainThread
    InventoryBridge inventory();

    /** The player's ender chest, 27 slots. */
    @MainThread
    InventoryBridge enderChest();

    /** The selected hotbar slot, 0 to 8. */
    @MainThread
    int heldSlot();

    /** Selects a hotbar slot, 0 to 8, and tells the client. Fires no {@link HeldSlotChange}. */
    @MainThread
    void setHeldSlot(int slot);

    /** The stack on the player's cursor while a container is open; empty otherwise. */
    @MainThread
    ItemSnapshot cursorItem();

    /** Sets the cursor stack and resends it to the client. */
    @MainThread
    void setCursorItem(ItemSnapshot stack);

    /** What the player has open. */
    @MainThread
    OpenView openView();

    /**
     * Opens a container for the player, closing the one that is open first. Fires the close hook
     * for the old one and the open hook for the new one.
     *
     * @return {@code false} when the player is dead, removed, or the open was refused
     */
    @MainThread
    boolean open(InventoryBridge container, String legacyTitle);

    /** Closes the open container, if any, as the game does when the player presses escape. */
    @MainThread
    void closeInventory();

    /** Resends the whole open container and the player inventory to the client. */
    @MainThread
    void updateInventory();
}
