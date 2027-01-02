// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.AnvilState;
import dev.brms.eris.bridge.EnchantState;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MerchantBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.platform.mixin.BaseContainerAccess;
import dev.brms.eris.mc1211.platform.mixin.CompoundContainerAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;

/**
 * A container behind the bridge. The game object is resolved on each call through a supplier: a
 * player's inventory is a new object after respawn, so the wrapper keys on the player UUID and
 * kind, and a horse's or a container entity's inventory on the entity's UUID; any other container,
 * a plugin-made one included, is kept strongly by the wrapper and keyed by its identity. {@link
 * #equals} follows the contract of {@link InventoryBridge}.
 */
final class McInventory implements InventoryBridge {

    /** What a wrapper stands for, the part of its identity that is not the container object. */
    enum Kind {
        PLAYER,
        ENDER_CHEST,
        HORSE,
        ENTITY,
        /** What a mob carries beside its equipment, keyed by the mob's UUID. */
        CARRIED,
        /** A player's own crafting inventory, keyed by the player's UUID. */
        OWN_GRID,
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
    private McEntity holder;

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

    /**
     * The player's own crafting inventory (ADR-070, P2): the result and the 2x2 grid of the own
     * menu, which is a new object after respawn and so is looked up on every operation.
     */
    static McInventory ofOwnGrid(ErisGameBridge bridge, McPlayer player) {
        return new McInventory(
                bridge,
                Kind.OWN_GRID,
                player.uuid(),
                () -> {
                    ServerPlayer live = player.livePlayer();
                    return live == null ? null : MenuTopContainer.ofOwnGrid(live.inventoryMenu);
                },
                null,
                "minecraft:crafting");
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

    /**
     * A horse's inventory (ADR-057 section 8), keyed by its UUID. The horse, its container and its
     * armour slot are asked for on every operation: the game replaces the container.
     */
    static McInventory ofHorse(ErisGameBridge bridge, McEntity horse) {
        McInventory made =
                new McInventory(
                        bridge,
                        Kind.HORSE,
                        horse.uuid(),
                        () ->
                                horse.live() instanceof AbstractHorse live
                                        ? new HorseContainer(live)
                                        : null,
                        null,
                        null);
        made.holder = horse;
        return made;
    }

    /**
     * The inventory of an entity that is itself a container, a chest boat or a chest minecart
     * (ADR-062), keyed by its UUID. The entity is looked up on every operation: after a dimension
     * change or a reload it is a new container, and this view follows it.
     */
    static McInventory ofEntity(ErisGameBridge bridge, McEntity entity, String menuKey) {
        McInventory made =
                new McInventory(
                        bridge,
                        Kind.ENTITY,
                        entity.uuid(),
                        () -> entity.live() instanceof ContainerEntity live ? live : null,
                        null,
                        menuKey);
        made.holder = entity;
        return made;
    }

    /**
     * The items a mob carries, an {@code InventoryCarrier} (ADR-071 "Mob data"), keyed by its UUID.
     * The live mob is asked for its container on every operation, as for a container entity, so no
     * copy is kept: once the mob is gone the view is empty and takes nothing.
     */
    static McInventory ofCarrier(ErisGameBridge bridge, McEntity mob) {
        McInventory made =
                new McInventory(
                        bridge,
                        Kind.CARRIED,
                        mob.uuid(),
                        () ->
                                mob.live() instanceof InventoryCarrier carrier
                                        ? carrier.getInventory()
                                        : null,
                        null,
                        null);
        made.holder = mob;
        return made;
    }

    /** A container block's inventory; {@code at} is its holder position. */
    static McInventory ofBlock(ErisGameBridge bridge, Container container, LocationRecord at) {
        McInventory made =
                new McInventory(bridge, Kind.CUSTOM, null, () -> container, container, null);
        made.blockAt = at;
        return made;
    }

    static McInventory ofContainer(ErisGameBridge bridge, Container container, String menuKey) {
        // A menu or a hopper reaching a container entity answers the entity's own view, so that it
        // equals the holder's inventory (ADR-062). A menu still open over a removed entity (the
        // close event) is keyed by the old object instead and keeps its slot count, as raw slots
        // would otherwise shift into the player's; it reads empty and takes no item.
        if (container instanceof ContainerEntity && container instanceof Entity entity) {
            if (!entity.isRemoved()) {
                return ofEntity(bridge, (McEntity) bridge.entity(entity), menuKey);
            }
            Container gone = new RemovedContainer(container);
            return new McInventory(bridge, Kind.CUSTOM, null, () -> gone, container, menuKey);
        }
        return new McInventory(bridge, Kind.CUSTOM, null, () -> container, container, menuKey);
    }

    /**
     * Wraps a container found in an open menu: the same wrapper identity as {@code ofContainer}.
     */
    static McInventory wrap(ErisGameBridge bridge, Container container, String menuKey) {
        return ofContainer(bridge, container, menuKey);
    }

    /** The slots of a station menu; two views of one menu are equal (same first container). */
    static McInventory ofStation(ErisGameBridge bridge, MenuTopContainer top, String menuKey) {
        McInventory made =
                new McInventory(bridge, Kind.CUSTOM, null, () -> top, top.key(), menuKey);
        made.blockAt = McStations.location(top.menu()).orElse(null);
        return made;
    }

    /** The menu behind a station's slots, or null for every other inventory. */
    private net.minecraft.world.inventory.AbstractContainerMenu stationMenu() {
        return source.get() instanceof MenuTopContainer station ? station.menu() : null;
    }

    @Override
    public Optional<AnvilState> anvil() {
        requireAccess("inventory anvil state");
        return McStations.anvil(stationMenu());
    }

    @Override
    public Optional<MerchantBridge> merchant() {
        requireAccess("inventory merchant state");
        return McStations.merchant(bridge, stationMenu());
    }

    @Override
    public Optional<EnchantState> enchanting() {
        requireAccess("inventory enchanting state");
        return McStations.enchanting(stationMenu());
    }

    @Override
    public Optional<String> recipeKey() {
        requireAccess("inventory recipe key");
        return McStations.recipeKey(stationMenu());
    }

    Container container() {
        return source.get();
    }

    /**
     * Whether a plugin made this container, so that its slots may be used from any thread (ADR-009
     * Amendment E).
     */
    boolean pluginMade() {
        return fixed instanceof PluginContainer;
    }

    /**
     * The guard of every slot operation: only a plugin's own container is open to other threads.
     */
    private void requireAccess(String operation) {
        if (!pluginMade()) {
            bridge.requireMainThread(operation);
        }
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
        requireAccess("inventory size");
        Container container = source.get();
        return container == null ? 0 : container.getContainerSize();
    }

    @Override
    public ItemSnapshot get(int slot) {
        requireAccess("inventory get");
        Container container = source.get();
        if (container == null) {
            return ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        }
        return bridge.itemCodec().snapshot(container.getItem(slot));
    }

    @Override
    public ItemSnapshot peek(int slot) {
        requireAccess("inventory peek");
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

    @Override
    public LiveStack live(int slot) {
        requireAccess("inventory get");
        Container container = source.get();
        return container == null ? null : view(container, slot, container.getItem(slot));
    }

    @Override
    public LiveStack peekLive(int slot) {
        requireAccess("inventory peek");
        Container container = source.get();
        List<net.minecraft.world.item.ItemStack> stored = pendingLoot(container);
        if (stored == null || slot < 0 || slot >= stored.size()) {
            return live(slot);
        }
        return view(container, slot, stored.get(slot));
    }

    /**
     * The view of what a slot answered, or null when it is empty (ADR-049 section 3). The object
     * itself is held only where the container keeps its own stacks and a second read answers the
     * same object.
     */
    private LiveStack view(
            Container container, int slot, net.minecraft.world.item.ItemStack stack) {
        // The item first: another thread may empty a plugin's stack between the two reads.
        net.minecraft.world.item.Item item = stack.getItem();
        if (stack.isEmpty() || item == net.minecraft.world.item.Items.AIR) {
            return null;
        }
        // A plugin's container is always a view of the object, never an adapter, whose writes
        // store into the slot: the slot may change between two reads off the server thread.
        return pluginMade() || keepsOwnStacks(container) && stored(container, slot) == stack
                ? McLiveStack.inPlace(bridge, this, slot, stack, item)
                : McLiveStack.adapter(bridge, this, slot, stack);
    }

    private static boolean keepsOwnStacks(Container container) {
        if (container instanceof HorseContainer slots) {
            // The armour slot answers the horse's own object.
            return keepsOwnStacks(slots.game());
        }
        if (container instanceof CompoundContainer) {
            CompoundContainerAccess halves = (CompoundContainerAccess) container;
            return keepsOwnStacks(halves.eris$first()) && keepsOwnStacks(halves.eris$second());
        }
        return container instanceof Inventory
                || container instanceof SimpleContainer
                || container instanceof BaseContainerBlockEntity
                || container instanceof ContainerEntity;
    }

    /**
     * The stack a slot holds, without generating a pending loot table; {@code ItemStack.EMPTY} for
     * a slot the container does not have.
     */
    static net.minecraft.world.item.ItemStack stored(Container container, int slot) {
        if (slot < 0 || slot >= container.getContainerSize()) {
            return net.minecraft.world.item.ItemStack.EMPTY;
        }
        List<net.minecraft.world.item.ItemStack> pending = pendingLoot(container);
        return pending != null && slot < pending.size()
                ? pending.get(slot)
                : container.getItem(slot);
    }

    /** Puts a stack into a slot and marks the container changed, without generating loot. */
    static void store(Container container, int slot, net.minecraft.world.item.ItemStack stack) {
        List<net.minecraft.world.item.ItemStack> pending = pendingLoot(container);
        if (pending != null && slot < pending.size()) {
            pending.set(slot, stack);
            stack.limitSize(container.getMaxStackSize(stack));
        } else {
            container.setItem(slot, stack);
        }
        container.setChanged();
    }

    @Override
    public void set(int slot, ItemSnapshot stack) {
        requireAccess("inventory set");
        Container container = require();
        if (!stack.isEmpty()) {
            refuseIfDead(container);
            refuseIfCarrierDead();
        }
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
        net.minecraft.world.item.ItemStack made = bridge.itemCodec().toStack(stack);
        // The game cannot save a count above 99, a player with one such stack is not saved at all,
        // and a player's inventory, unlike other containers, takes any count in setItem. The limit
        // is a view's (ADR-049), so that a mod's larger stacks are not cut.
        // The same for a horse's armour slot, whose setter takes any count, and for a station,
        // whose result a number key moves into the player's inventory as it is.
        if (container instanceof Inventory
                || container instanceof MenuTopContainer
                || container instanceof HorseContainer && slot == HorseContainer.ARMOR_SLOT) {
            made.limitSize(McLiveStack.limit(container, stored(container, slot).getCount()));
        }
        container.setItem(slot, made);
        container.setChanged();
    }

    /**
     * Refuses to put an item into a dead horse: the game has dropped its contents already and
     * nothing drops what is added later (ADR-057 section 8). A removed container entity takes no
     * item either (ADR-062).
     */
    static void refuseIfDead(Container container) {
        if (container instanceof RemovedContainer) {
            throw RemovedContainer.refusal();
        }
        if (container instanceof HorseContainer slots && slots.dead()) {
            throw new IllegalStateException("The horse is dead: the item would be lost");
        }
    }

    /**
     * Refuses to add to what a dead mob carries: the game dropped or discarded it already, so what
     * is added later would be lost.
     */
    void refuseIfCarrierDead() {
        if (kind == Kind.CARRIED
                && holder.handle() instanceof LivingEntity mob
                && mob.isDeadOrDying()) {
            throw new IllegalStateException("The mob is dead: the item would be lost");
        }
    }

    @Override
    public int maxStackSize() {
        requireAccess("inventory max stack size");
        Container container = source.get();
        return container == null ? 64 : container.getMaxStackSize();
    }

    @Override
    public Optional<String> menuTypeKey() {
        return Optional.ofNullable(menuTypeKey);
    }

    @Override
    public Optional<EntityBridge> holderEntity() {
        if (kind == Kind.HORSE || kind == Kind.ENTITY || kind == Kind.CARRIED) {
            return Optional.of(holder);
        }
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
        requireAccess("inventory viewers");
        if (kind == Kind.OWN_GRID) {
            // As Paper, where the player always views his own crafting inventory.
            List<PlayerBridge> own = new ArrayList<>();
            bridge.player(owner).ifPresent(own::add);
            return own;
        }
        Container container = gameContainer();
        if (container == null) {
            return new ArrayList<>();
        }
        // Off the server thread (a plugin's container only) the player list and the menus may
        // change under the walk: it is retried, never thrown, as other racy reads (ADR-009).
        return McBossBars.read(() -> openBy(container), new ArrayList<>());
    }

    private List<PlayerBridge> openBy(Container container) {
        List<PlayerBridge> viewers = new ArrayList<>();
        for (ServerPlayer player : bridge.server().getPlayerList().getPlayers()) {
            if (isOpenBy(player, container)) {
                // Never stores a wrapper: off the server thread the player may have left.
                viewers.add(bridge.ownerPlayer(player));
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
        requireAccess("inventory clear");
        Container container = source.get();
        if (container != null) {
            container.clearContent();
            container.setChanged();
        }
    }

    @Override
    public Object nativeHandle() {
        return gameContainer();
    }

    /** The game object a menu's slots point at; for a horse, without the armour slot. */
    private Container gameContainer() {
        Container container = source.get();
        if (container instanceof RemovedContainer gone) {
            return gone.game();
        }
        if (container instanceof MenuTopContainer station) {
            return station.key();
        }
        return container instanceof HorseContainer slots ? slots.game() : container;
    }

    boolean isHorseInventory() {
        return kind == Kind.HORSE;
    }

    boolean isCarriedInventory() {
        return kind == Kind.CARRIED;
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
