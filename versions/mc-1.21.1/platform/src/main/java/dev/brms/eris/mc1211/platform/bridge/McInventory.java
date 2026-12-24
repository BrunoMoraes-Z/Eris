// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.platform.mixin.BaseContainerAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;

/**
 * A container behind the bridge. The game object is resolved on each call through a supplier: a
 * player's inventory is a new object after respawn, so the wrapper keys on the player UUID and
 * kind; a plugin-made container is kept strongly by the wrapper and keyed by the container's
 * identity. {@link #equals} follows the contract of {@link InventoryBridge}.
 */
final class McInventory implements InventoryBridge {

    /** What a wrapper stands for, the part of its identity that is not the container object. */
    enum Kind {
        PLAYER,
        ENDER_CHEST,
        CUSTOM
    }

    /**
     * {@code -Deris.debug.items=true}: warn when an origin-less snapshot replaces a modded item.
     */
    private static final boolean DEBUG_ORIGINLESS = Boolean.getBoolean("eris.debug.items");

    private final ErisGameBridge bridge;
    private final Kind kind;
    private final UUID owner;
    private final Supplier<Container> source;
    private final Container fixed;
    private final String menuTypeKey;
    private LocationRecord blockAt;

    private McInventory(
            ErisGameBridge bridge,
            Kind kind,
            UUID owner,
            Supplier<Container> source,
            Container fixed,
            String menuTypeKey) {
        this.bridge = bridge;
        this.kind = kind;
        this.owner = owner;
        this.source = source;
        this.fixed = fixed;
        this.menuTypeKey = menuTypeKey;
    }

    static McInventory ofPlayer(ErisGameBridge bridge, McPlayer player) {
        return new McInventory(
                bridge,
                Kind.PLAYER,
                player.uuid(),
                () -> {
                    ServerPlayer live = player.livePlayer();
                    return live == null ? null : live.getInventory();
                },
                null,
                null);
    }

    static McInventory ofEnderChest(ErisGameBridge bridge, McPlayer player) {
        return new McInventory(
                bridge,
                Kind.ENDER_CHEST,
                player.uuid(),
                () -> {
                    ServerPlayer live = player.livePlayer();
                    return live == null ? null : live.getEnderChestInventory();
                },
                null,
                "minecraft:generic_9x3");
    }

    /** A container block's inventory; {@code at} is its holder position. */
    static McInventory ofBlock(ErisGameBridge bridge, Container container, LocationRecord at) {
        McInventory made =
                new McInventory(bridge, Kind.CUSTOM, null, () -> container, container, null);
        made.blockAt = at;
        return made;
    }

    static McInventory ofContainer(ErisGameBridge bridge, Container container, String menuKey) {
        return new McInventory(bridge, Kind.CUSTOM, null, () -> container, container, menuKey);
    }

    /**
     * Wraps a container found in an open menu: the same wrapper identity as {@code ofContainer}.
     */
    static McInventory wrap(ErisGameBridge bridge, Container container, String menuKey) {
        return ofContainer(bridge, container, menuKey);
    }

    Container container() {
        return source.get();
    }

    private Container require() {
        Container container = source.get();
        if (container == null) {
            throw new IllegalStateException("The container is gone");
        }
        return container;
    }

    @Override
    public int size() {
        bridge.requireMainThread("inventory size");
        Container container = source.get();
        return container == null ? 0 : container.getContainerSize();
    }

    @Override
    public ItemSnapshot get(int slot) {
        bridge.requireMainThread("inventory get");
        Container container = source.get();
        if (container == null) {
            return ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        }
        return bridge.itemCodec().snapshot(container.getItem(slot));
    }

    @Override
    public ItemSnapshot peek(int slot) {
        bridge.requireMainThread("inventory peek");
        List<net.minecraft.world.item.ItemStack> stored = pendingLoot(source.get());
        if (stored == null || slot < 0 || slot >= stored.size()) {
            return get(slot);
        }
        return bridge.itemCodec().snapshot(stored.get(slot));
    }

    /**
     * The stored list of a container whose loot table is still pending, or null. A double chest and
     * a mod's own container are not covered: reading them goes through {@code getItem}.
     */
    private static List<net.minecraft.world.item.ItemStack> pendingLoot(Container container) {
        if (container instanceof RandomizableContainerBlockEntity block
                && block.getLootTable() != null) {
            return ((BaseContainerAccess) block).eris$getItems();
        }
        if (container instanceof ContainerEntity entity && entity.getLootTable() != null) {
            return entity.getItemStacks();
        }
        return null;
    }

    // ADR-049 track V2 replaces both stubs; nothing calls them before V3.
    @Override
    public LiveStack live(int slot) {
        throw new UnsupportedOperationException("live stacks: ADR-049 track V2");
    }

    @Override
    public LiveStack peekLive(int slot) {
        throw new UnsupportedOperationException("live stacks: ADR-049 track V2");
    }

    @Override
    public void set(int slot, ItemSnapshot stack) {
        bridge.requireMainThread("inventory set");
        Container container = require();
        if (DEBUG_ORIGINLESS && stack.origin() == null && !stack.isEmpty()) {
            net.minecraft.world.item.ItemStack old = container.getItem(slot);
            if (!old.isEmpty()
                    && !net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getKey(old.getItem())
                            .getNamespace()
                            .equals("minecraft")) {
                bridge.logFailure(
                        "inventory set (debug): a snapshot without origin replaces the modded item "
                                + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(
                                        old.getItem())
                                + " in slot "
                                + slot,
                        new Throwable("origin is null"));
            }
        }
        container.setItem(slot, bridge.itemCodec().toStack(stack));
        container.setChanged();
    }

    @Override
    public int maxStackSize() {
        bridge.requireMainThread("inventory max stack size");
        Container container = source.get();
        return container == null ? 64 : container.getMaxStackSize();
    }

    @Override
    public Optional<String> menuTypeKey() {
        return Optional.ofNullable(menuTypeKey);
    }

    @Override
    public Optional<EntityBridge> holderEntity() {
        if (owner == null) {
            return Optional.empty();
        }
        return bridge.player(owner).map(p -> (EntityBridge) p);
    }

    @Override
    public Optional<LocationRecord> holderBlock() {
        return Optional.ofNullable(blockAt);
    }

    @Override
    public List<PlayerBridge> viewers() {
        bridge.requireMainThread("inventory viewers");
        Container container = source.get();
        List<PlayerBridge> viewers = new ArrayList<>();
        if (container == null) {
            return viewers;
        }
        for (ServerPlayer player : bridge.server().getPlayerList().getPlayers()) {
            if (isOpenBy(player, container)) {
                viewers.add(bridge.wrap(player));
            }
        }
        return viewers;
    }

    private static boolean isOpenBy(Player player, Container container) {
        if (player.containerMenu == null || player.containerMenu == player.inventoryMenu) {
            return false;
        }
        for (var slot : player.containerMenu.slots) {
            if (slot.container == container) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void clear() {
        bridge.requireMainThread("inventory clear");
        Container container = source.get();
        if (container != null) {
            container.clearContent();
            container.setChanged();
        }
    }

    @Override
    public Object nativeHandle() {
        return source.get();
    }

    boolean isPlayerInventory() {
        return kind == Kind.PLAYER;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof McInventory other) || kind != other.kind) {
            return false;
        }
        return kind == Kind.CUSTOM ? fixed == other.fixed : Objects.equals(owner, other.owner);
    }

    @Override
    public int hashCode() {
        return kind == Kind.CUSTOM ? System.identityHashCode(fixed) : Objects.hash(kind, owner);
    }
}
