// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.mc1211.paper.generated.UnsupportedInventory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * A Bukkit {@code Inventory} over a bridge container (ADR-020). Slot reads return views of the
 * stack objects (ADR-049), as Paper's {@code CraftInventory}: changing a returned stack changes the
 * slot while the slot holds that object, and a write to the slot leaves the returned stack as it
 * was. The bulk operations ({@code addItem}, {@code removeItem}, {@code contains}, {@code first},
 * {@code remove}) follow Paper's documented behaviour (stack merging up to the item's maximum,
 * leftovers keyed by argument index) over {@code get}/{@code set}, so the bridge needs nothing
 * more.
 *
 * <p>An inventory a plugin made may be read and written from any thread, as on Paper (ADR-009
 * Amendment E). Those of players, blocks and entities belong to the server thread: the bridge
 * throws {@code Asynchronous inventory ...!} elsewhere, where Paper races. Public and non-final for
 * the CraftBukkit facade.
 */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
public class ErisInventory extends UnsupportedInventory {

    /** Clamp empty-slot placement of modded items to their own maximum (default on). */
    private static final boolean CLAMP_MODDED =
            Boolean.parseBoolean(System.getProperty("eris.items.clampModdedStacks", "true"));

    private final ErisServer server;
    private final InventoryBridge bridge;
    private final InventoryHolder holder;
    private volatile String title;
    private InventoryHolder stationHolder; // main thread only

    protected ErisInventory(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        this.server = server;
        this.bridge = bridge;
        this.holder = holder;
    }

    /** The bridge container. */
    public final InventoryBridge bridge() {
        return bridge;
    }

    public final ErisServer erisServer() {
        return server;
    }

    final void title(String legacyTitle) {
        this.title = legacyTitle;
    }

    final String title() {
        return title;
    }

    private ErisItems items() {
        return server.items();
    }

    /** Changes the amount of the stack in a slot, which Paper does on the stack itself. */
    private void change(int slot, ItemSnapshot stack) {
        // As Paper: the amount changes on the stack object, so an older view shows it, and the slot
        // then gets a copy.
        LiveStack live = bridge.live(slot);
        if (live != null) {
            server.objects().held(bridge, live).setCount(stack.count());
            if (server.objects().dyingOwns(bridge)) {
                // ADR-049 section 5: the changed object is the listed drop and stays in the slot,
                // so the next change reaches it too.
                return;
            }
        }
        bridge.set(slot, stack);
    }

    /** Slots addable by {@code addItem}: every slot except a player's armor and off hand. */
    int storageSize() {
        return contentSize();
    }

    /**
     * The slots {@code getContents} and the searches cover: all of them, except the separate result
     * of a station, which is its last slot ({@link ResultStation}).
     */
    private int contentSize() {
        int size = bridge.size();
        return this instanceof ResultStation && size > 0 ? size - 1 : size;
    }

    // --- size, slots -------------------------------------------------------------------------

    @Override
    public int getSize() {
        return bridge.size();
    }

    @Override
    public int getMaxStackSize() {
        return bridge.maxStackSize();
    }

    @Override
    public void setMaxStackSize(int size) {
        throw Unsupported.method("Inventory#setMaxStackSize(int)");
    }

    @Override
    public ItemStack getItem(int index) {
        Preconditions.checkElementIndex(index, getSize(), "index");
        return server.objects().view(bridge, index, false);
    }

    @Override
    public void setItem(int index, ItemStack item) {
        Preconditions.checkElementIndex(index, getSize(), "index");
        bridge.set(index, items().snapshotOf(item));
    }

    @Override
    public ItemStack[] getContents() {
        ItemStack[] result = new ItemStack[contentSize()];
        for (int i = 0; i < result.length; i++) {
            // peek, not getItem: listing a loot chest does not generate its loot, as on Paper.
            result[i] = server.objects().view(bridge, i, true);
            if (result[i] == null && this instanceof CraftingSlots) {
                // As Paper's CraftInventoryCrafting: an empty slot is a stack of air, so there is
                // no free slot and addItem never puts into the grid or the result.
                result[i] = items().stack(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
            }
        }
        return result;
    }

    @Override
    public ItemStack[] getStorageContents() {
        return getContents();
    }

    @Override
    public void setContents(ItemStack[] contents) {
        Preconditions.checkArgument(
                contents.length <= getSize(),
                "Invalid inventory size (%s); expected %s or less",
                contents.length,
                getSize());
        for (int i = 0; i < getSize(); i++) {
            setItem(i, i >= contents.length ? null : contents[i]);
        }
    }

    @Override
    public void setStorageContents(ItemStack[] contents) {
        setContents(contents);
    }

    // --- searching ---------------------------------------------------------------------------

    private List<Integer> storageSlots() {
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < storageSize(); i++) {
            slots.add(i);
        }
        return slots;
    }

    private static Material typeOf(ItemSnapshot snapshot, ErisItems items) {
        return snapshot.isEmpty() ? Material.AIR : items.materialOf(snapshot.typeKey());
    }

    @Override
    public boolean contains(Material material) {
        Preconditions.checkArgument(material != null, "Material cannot be null");
        return first(material) != -1;
    }

    @Override
    public boolean contains(ItemStack item) {
        return item != null && first(item) != -1;
    }

    @Override
    public boolean contains(Material material, int amount) {
        Preconditions.checkArgument(material != null, "Material cannot be null");
        if (amount <= 0) {
            return true;
        }
        for (int i = 0; i < contentSize(); i++) {
            ItemSnapshot snapshot = bridge.peek(i);
            if (!snapshot.isEmpty()
                    && typeOf(snapshot, items()) == material
                    && (amount -= snapshot.count()) <= 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean contains(ItemStack item, int amount) {
        if (item == null) {
            return false;
        }
        if (amount <= 0) {
            return true;
        }
        for (int i = 0; i < contentSize(); i++) {
            ItemSnapshot snapshot = bridge.peek(i);
            if (!snapshot.isEmpty() && item.equals(items().stack(snapshot)) && --amount <= 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean containsAtLeast(ItemStack item, int amount) {
        if (item == null) {
            return false;
        }
        if (amount <= 0) {
            return true;
        }
        // Storage slots only, as Paper and removeItem: armor and off hand do not count.
        for (int i = 0; i < storageSize(); i++) {
            ItemSnapshot snapshot = bridge.peek(i);
            if (!snapshot.isEmpty()
                    && item.isSimilar(items().stack(snapshot))
                    && (amount -= snapshot.count()) <= 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    public HashMap<Integer, ItemStack> all(Material material) {
        Preconditions.checkArgument(material != null, "Material cannot be null");
        HashMap<Integer, ItemStack> slots = new HashMap<>();
        for (int i = 0; i < contentSize(); i++) {
            ItemStack view = server.objects().view(bridge, i, true);
            if (view != null && view.getType() == material) {
                slots.put(i, view);
            }
        }
        return slots;
    }

    @Override
    public HashMap<Integer, ItemStack> all(ItemStack item) {
        HashMap<Integer, ItemStack> slots = new HashMap<>();
        if (item != null) {
            ItemSnapshot wanted = items().snapshotOf(item);
            for (int i = 0; i < contentSize(); i++) {
                ItemSnapshot snapshot = bridge.peek(i);
                if (!snapshot.isEmpty()
                        && items().similar(snapshot, wanted)
                        && snapshot.count() == wanted.count()) {
                    slots.put(i, server.objects().view(bridge, i, true));
                }
            }
        }
        return slots;
    }

    @Override
    public int first(Material material) {
        Preconditions.checkArgument(material != null, "Material cannot be null");
        for (int i = 0; i < contentSize(); i++) {
            ItemSnapshot snapshot = bridge.peek(i);
            if (!snapshot.isEmpty() && typeOf(snapshot, items()) == material) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public int first(ItemStack item) {
        return firstSlot(item, true);
    }

    private int firstSlot(ItemStack item, boolean withAmount) {
        if (item == null) {
            return -1;
        }
        ItemSnapshot wanted = items().snapshotOf(item);
        for (int i = 0; i < contentSize(); i++) {
            ItemSnapshot snapshot = bridge.peek(i);
            if (snapshot.isEmpty()) {
                continue;
            }
            if (items().similar(snapshot, wanted)
                    && (!withAmount || snapshot.count() == wanted.count())) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public int firstEmpty() {
        if (this instanceof CraftingSlots) {
            return -1;
        }
        for (int i : storageSlots()) {
            if (bridge.peek(i).isEmpty()) {
                return i;
            }
        }
        return -1;
    }

    /** The free slot for a write: reads with get, so pending loot is generated first. */
    private int freeSlotForWrite() {
        if (this instanceof CraftingSlots) {
            return -1;
        }
        for (int i : storageSlots()) {
            if (bridge.get(i).isEmpty()) {
                return i;
            }
        }
        return -1;
    }

    private int firstPartial(ItemSnapshot wanted, int maxStack) {
        for (int i : storageSlots()) {
            ItemSnapshot snapshot = bridge.get(i);
            if (!snapshot.isEmpty()
                    && items().similar(snapshot, wanted)
                    && snapshot.count() < maxStack) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < contentSize(); i++) {
            if (!bridge.get(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    // --- adding and removing ------------------------------------------------------------------

    private int maxStackOf(ItemSnapshot snapshot) {
        String override = snapshot.set().get("minecraft:max_stack_size");
        int itemMax =
                override != null
                        ? ((Number) Snbt.parse(override)).intValue()
                        : items().info(snapshot.typeKey()).map(i -> i.maxStackSize()).orElse(64);
        return itemMax;
    }

    @Override
    public HashMap<Integer, ItemStack> addItem(ItemStack... items) {
        Preconditions.checkArgument(items != null, "items cannot be null");
        HashMap<Integer, ItemStack> leftover = new HashMap<>();
        for (int i = 0; i < items.length; i++) {
            ItemStack item = items[i];
            Preconditions.checkArgument(item != null, "item cannot be null");
            ItemSnapshot remaining = items().snapshotOf(item);
            if (remaining.isEmpty()) {
                continue;
            }
            int itemMax = maxStackOf(remaining);
            // Paper puts a stack up to the container maximum into an empty slot. For a modded item
            // (not the minecraft namespace) the placement is clamped to the item's own maximum so
            // a mod's stack-size rule holds (ADR-020; switch eris.items.clampModdedStacks).
            int slotMax =
                    CLAMP_MODDED && !remaining.typeKey().startsWith("minecraft:")
                            ? Math.min(bridge.maxStackSize(), itemMax)
                            : bridge.maxStackSize();
            while (true) {
                int partial = firstPartial(remaining, itemMax);
                if (partial == -1) {
                    int free = freeSlotForWrite();
                    if (free == -1) {
                        item.setAmount(remaining.count());
                        leftover.put(i, item);
                        break;
                    }
                    if (remaining.count() > slotMax) {
                        bridge.set(free, remaining.withCount(slotMax).withoutOrigin());
                        remaining = remaining.withCount(remaining.count() - slotMax);
                    } else {
                        bridge.set(free, remaining);
                        break;
                    }
                } else {
                    ItemSnapshot present = bridge.get(partial);
                    int total = present.count() + remaining.count();
                    if (total <= itemMax) {
                        change(partial, present.withCount(total));
                        break;
                    }
                    change(partial, present.withCount(itemMax));
                    remaining = remaining.withCount(total - itemMax);
                }
            }
        }
        return leftover;
    }

    @Override
    public HashMap<Integer, ItemStack> removeItem(ItemStack... items) {
        return takeItems(items, true);
    }

    @Override
    public HashMap<Integer, ItemStack> removeItemAnySlot(ItemStack... items) {
        return takeItems(items, false);
    }

    private HashMap<Integer, ItemStack> takeItems(ItemStack[] items, boolean storageOnly) {
        Preconditions.checkArgument(items != null, "items cannot be null");
        HashMap<Integer, ItemStack> leftover = new HashMap<>();
        int limit = storageOnly ? storageSize() : contentSize();
        for (int i = 0; i < items.length; i++) {
            ItemStack item = items[i];
            Preconditions.checkArgument(
                    item != null, "ItemStack at index " + i + " cannot be null");
            ItemSnapshot wanted = items().snapshotOf(item);
            int toDelete = wanted.count();
            for (int slot = 0; slot < limit && toDelete > 0; slot++) {
                ItemSnapshot present = bridge.get(slot);
                if (present.isEmpty() || !items().similar(present, wanted)) {
                    continue;
                }
                if (present.count() <= toDelete) {
                    toDelete -= present.count();
                    bridge.set(slot, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
                } else {
                    change(slot, present.withCount(present.count() - toDelete));
                    toDelete = 0;
                }
            }
            if (toDelete > 0) {
                item.setAmount(toDelete);
                leftover.put(i, item);
            }
        }
        return leftover;
    }

    @Override
    public void remove(Material material) {
        Preconditions.checkArgument(material != null, "Material cannot be null");
        for (int i = 0; i < contentSize(); i++) {
            ItemSnapshot snapshot = bridge.get(i);
            if (!snapshot.isEmpty() && typeOf(snapshot, items()) == material) {
                clear(i);
            }
        }
    }

    @Override
    public void remove(ItemStack item) {
        if (item == null) {
            return;
        }
        ItemSnapshot wanted = items().snapshotOf(item);
        for (int i = 0; i < contentSize(); i++) {
            if (items().similar(bridge.get(i), wanted) && bridge.get(i).count() == wanted.count()) {
                clear(i);
            }
        }
    }

    @Override
    public void clear(int index) {
        setItem(index, null);
    }

    @Override
    public void clear() {
        bridge.clear();
    }

    // --- identity and views -------------------------------------------------------------------

    @Override
    public List<HumanEntity> getViewers() {
        List<HumanEntity> viewers = new ArrayList<>();
        for (dev.brms.eris.bridge.PlayerBridge player : bridge.viewers()) {
            viewers.add(server.objects().player(player));
        }
        return viewers;
    }

    @Override
    public int close() {
        int count = 0;
        for (dev.brms.eris.bridge.PlayerBridge player : bridge.viewers()) {
            player.closeInventory();
            count++;
        }
        return count;
    }

    /**
     * The type the holder of a block state or the menu of a container names, or null. Shared with
     * the CraftBukkit facade to choose the inventory class.
     */
    public static InventoryType declaredType(InventoryBridge bridge, InventoryHolder holder) {
        if (holder instanceof Containers.StateHolder state) {
            return state.type();
        }
        if (holder instanceof ContainerHolder) {
            return null;
        }
        Optional<String> menu = bridge.menuTypeKey();
        if (menu.isEmpty()) {
            return null;
        }
        // The player's own crafting inventory (ADR-070, P2), held by the player as on Paper.
        if (holder instanceof org.bukkit.entity.HumanEntity
                && menu.get().equals("minecraft:crafting")
                && bridge.size() == 5) {
            return InventoryType.CRAFTING;
        }
        InventoryType station = stationType(menu.get(), bridge);
        return station != null ? station : containerType(menu.get());
    }

    /** The type the menu key of a container that is no station names, or null. */
    private static InventoryType containerType(String menu) {
        return switch (menu) {
            case "minecraft:beacon" -> InventoryType.BEACON;
            case "minecraft:hopper" -> InventoryType.HOPPER;
            case "minecraft:generic_3x3" -> InventoryType.DISPENSER;
            case "minecraft:furnace" -> InventoryType.FURNACE;
            case "minecraft:blast_furnace" -> InventoryType.BLAST_FURNACE;
            case "minecraft:smoker" -> InventoryType.SMOKER;
            case "minecraft:brewing_stand" -> InventoryType.BREWING;
            default -> null;
        };
    }

    /**
     * The type of a vanilla station, or null. The size is checked as well as the key: a mod's
     * subclass of a station menu keeps the vanilla menu type while its container is only one part
     * of the window.
     */
    private static InventoryType stationType(String menu, InventoryBridge bridge) {
        InventoryType type =
                switch (menu) {
                    case "minecraft:crafting" -> InventoryType.WORKBENCH;
                    case "minecraft:anvil" -> InventoryType.ANVIL;
                    case "minecraft:smithing" -> InventoryType.SMITHING;
                    case "minecraft:grindstone" -> InventoryType.GRINDSTONE;
                    case "minecraft:stonecutter" -> InventoryType.STONECUTTER;
                    case "minecraft:loom" -> InventoryType.LOOM;
                    case "minecraft:cartography_table" -> InventoryType.CARTOGRAPHY;
                    case "minecraft:enchantment" -> InventoryType.ENCHANTING;
                    case "minecraft:merchant" -> InventoryType.MERCHANT;
                    default -> null;
                };
        if (type == null) {
            return null;
        }
        int slots =
                switch (menu) {
                    case "minecraft:crafting" -> 10;
                    case "minecraft:smithing", "minecraft:loom" -> 4;
                    case "minecraft:stonecutter", "minecraft:enchantment" -> 2;
                    default -> 3;
                };
        if (bridge.size() != slots) {
            return null;
        }
        // The enchanting and trading menus have one container, so a mod's subclass has the size
        // too: only the state of the vanilla menu tells them apart.
        boolean vanilla =
                switch (type.name()) {
                    case "ENCHANTING" -> bridge.enchanting().isPresent();
                    case "MERCHANT" -> bridge.merchant().isPresent();
                    default -> true;
                };
        return vanilla ? type : null;
    }

    /** The wrapper of the class Paper gives this kind of container, without the facade. */
    @SuppressWarnings("deprecation") // the variant tells the breed, a mod's horse included
    static ErisInventory create(ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        if (holder instanceof org.bukkit.entity.AbstractHorse horse) {
            // By name, as the switch below.
            return switch (horse.getVariant().name()) {
                case "HORSE" -> new ErisHorseInventory(server, bridge, holder);
                case "LLAMA" -> new ErisLlamaInventory(server, bridge, holder);
                default -> new ErisSaddledInventory(server, bridge, holder);
            };
        }
        InventoryType declared = declaredType(bridge, holder);
        if (declared == InventoryType.BREWING) {
            return new ErisBrewerInventory(server, bridge, holder);
        }
        if (isFurnace(declared)) {
            return new ErisFurnaceInventory(server, bridge, holder);
        }
        if (declared == null) {
            return new ErisInventory(server, bridge, holder) {};
        }
        // By name: an enum switch would initialise InventoryType, which needs the server.
        return switch (declared.name()) {
            case "WORKBENCH", "CRAFTING" -> new ErisCraftingInventory(server, bridge, holder);
            case "ANVIL" -> new ErisAnvilInventory(server, bridge, holder);
            case "SMITHING" -> new ErisSmithingInventory(server, bridge, holder);
            case "GRINDSTONE" -> new ErisGrindstoneInventory(server, bridge, holder);
            case "STONECUTTER" -> new ErisStonecutterInventory(server, bridge, holder);
            case "LOOM" -> new ErisLoomInventory(server, bridge, holder);
            case "CARTOGRAPHY" -> new ErisCartographyInventory(server, bridge, holder);
            case "ENCHANTING" -> new ErisEnchantingInventory(server, bridge, holder);
            case "MERCHANT" -> new ErisMerchantInventory(server, bridge, holder);
            default -> new ErisInventory(server, bridge, holder) {};
        };
    }

    public static boolean isFurnace(InventoryType type) {
        return type == InventoryType.FURNACE
                || type == InventoryType.BLAST_FURNACE
                || type == InventoryType.SMOKER;
    }

    private InventoryType stationClassType() {
        if (this instanceof CraftingSlots) {
            // Only the player's own crafting inventory has a player as its given holder.
            return holder instanceof org.bukkit.entity.HumanEntity
                    ? InventoryType.CRAFTING
                    : InventoryType.WORKBENCH;
        }
        if (this instanceof AnvilSlots) {
            return InventoryType.ANVIL;
        }
        if (this instanceof SmithingSlots) {
            return InventoryType.SMITHING;
        }
        if (this instanceof GrindstoneSlots) {
            return InventoryType.GRINDSTONE;
        }
        if (this instanceof StonecutterSlots) {
            return InventoryType.STONECUTTER;
        }
        if (this instanceof LoomSlots) {
            return InventoryType.LOOM;
        }
        if (this instanceof CartographySlots) {
            return InventoryType.CARTOGRAPHY;
        }
        if (this instanceof EnchantingSlots) {
            return InventoryType.ENCHANTING;
        }
        return this instanceof MerchantSlots ? InventoryType.MERCHANT : null;
    }

    @Override
    public InventoryType getType() {
        if (holder instanceof ContainerHolder container) {
            return container.type();
        }
        // A station answers from its class, fixed when the wrapper was made: the size and state of
        // the window are not asked again, which a plugin may do from another thread.
        InventoryType declared = stationClassType();
        if (declared == null) {
            declared =
                    holder instanceof Containers.StateHolder state
                            ? state.type()
                            : bridge.menuTypeKey().map(ErisInventory::containerType).orElse(null);
        }
        return declared == null ? InventoryType.CHEST : declared;
    }

    @Override
    public InventoryHolder getHolder() {
        if (holder instanceof ContainerHolder container) {
            return container.resolve();
        }
        return holder == null ? stationHolder() : holder;
    }

    /**
     * Paper's holder of a station's window: the crafting player, and for the other stations with a
     * block the {@code BlockInventoryHolder} of it (the player's position for a window a plugin
     * opened). Null for every other container without a holder.
     */
    private InventoryHolder stationHolder() {
        InventoryHolder known = stationHolder;
        if (known != null) {
            return known;
        }
        if (this instanceof CraftingSlots) {
            var viewers = bridge.viewers();
            known = viewers.isEmpty() ? null : server.objects().player(viewers.getFirst());
        } else if (this instanceof ResultStation || this instanceof EnchantingSlots) {
            known =
                    bridge.holderBlock()
                            .map(at -> stationBlock(server.objects().location(at).getBlock()))
                            .orElse(null);
        }
        stationHolder = known;
        return known;
    }

    private InventoryHolder stationBlock(org.bukkit.block.Block block) {
        return new org.bukkit.inventory.BlockInventoryHolder() {
            @Override
            public org.bukkit.block.Block getBlock() {
                return block;
            }

            @Override
            public org.bukkit.inventory.Inventory getInventory() {
                return ErisInventory.this;
            }
        };
    }

    @Override
    public InventoryHolder getHolder(boolean useSnapshot) {
        InventoryHolder found = getHolder();
        // Without a snapshot, a write to the holder's persistent data must reach the block.
        if (!useSnapshot
                && found instanceof org.bukkit.block.TileState state
                && state.isPlaced()
                && state.isSnapshot()
                && state.getBlock().getState(false) instanceof InventoryHolder live) {
            return live;
        }
        return found;
    }

    @Override
    public ListIterator<ItemStack> iterator() {
        return iterator(0);
    }

    @Override
    public ListIterator<ItemStack> iterator(int index) {
        if (index < 0) {
            index += getSize() + 1;
        }
        return new SlotIterator(index);
    }

    @Override
    public Location getLocation() {
        if (holder instanceof ContainerHolder container) {
            return container.location();
        }
        // The same view reached through a menu (ADR-062): the container entity's own place.
        if (holder instanceof org.bukkit.entity.Minecart
                || holder instanceof org.bukkit.entity.ChestBoat) {
            return ((org.bukkit.entity.Entity) holder).getLocation();
        }
        // As Paper: the own crafting inventory stands where its player does.
        if (this instanceof CraftingSlots && holder instanceof org.bukkit.entity.HumanEntity own) {
            return own.getLocation();
        }
        if (this instanceof MerchantSlots) {
            // As Paper: a trading window stands where the trading entity does.
            var trader = bridge.merchant().flatMap(merchant -> merchant.entity());
            if (trader.isPresent()) {
                return server.objects().entity(trader.get()).getLocation();
            }
        }
        return bridge.holderBlock().map(at -> server.objects().location(at)).orElse(null);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisInventory other && bridge.equals(other.bridge);
    }

    @Override
    public int hashCode() {
        return bridge.hashCode();
    }

    private final class SlotIterator implements ListIterator<ItemStack> {
        private int next;

        SlotIterator(int start) {
            this.next = start;
        }

        @Override
        public boolean hasNext() {
            return next < getSize();
        }

        @Override
        public ItemStack next() {
            return getItem(next++);
        }

        @Override
        public boolean hasPrevious() {
            return next > 0;
        }

        @Override
        public ItemStack previous() {
            return getItem(--next);
        }

        @Override
        public int nextIndex() {
            return next;
        }

        @Override
        public int previousIndex() {
            return next - 1;
        }

        @Override
        public void remove() {
            throw new UnsupportedOperationException("Inventory iterators cannot remove");
        }

        @Override
        public void set(ItemStack stack) {
            setItem(next - 1, stack);
        }

        @Override
        public void add(ItemStack stack) {
            throw new UnsupportedOperationException("Inventory iterators cannot add");
        }
    }
}
