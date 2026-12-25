// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPlayerInventory;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * A player's inventory: 41 slots in Bukkit's layout, hotbar 0-8, main 9-35, boots to helmet 36-39,
 * off hand 40, the same as the game's (ADR-020). Views of the stack objects (ADR-049), null for an
 * empty slot from {@code getItem(int)} and an air stack from the hand getters and {@code
 * getItem(EquipmentSlot)}, as Paper's {@code CraftInventoryPlayer}.
 */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
public class ErisPlayerInventory extends UnsupportedPlayerInventory {

    static final int STORAGE = 36;
    static final int BOOTS = 36;
    static final int OFF_HAND = 40;

    private final ErisServer server;
    private final InventoryBridge bridge;
    private final InventoryHolder holder;

    protected ErisPlayerInventory(
            ErisServer server, InventoryBridge bridge, InventoryHolder holder) {
        super(server, bridge, holder);
        this.server = server;
        this.bridge = bridge;
        this.holder = holder;
    }

    private PlayerBridge player() {
        return (PlayerBridge) bridge.holderEntity().orElseThrow();
    }

    @Override
    public ItemStack[] getStorageContents() {
        ItemStack[] result = new ItemStack[STORAGE];
        for (int i = 0; i < STORAGE; i++) {
            result[i] = getItem(i);
        }
        return result;
    }

    @Override
    public void setStorageContents(ItemStack[] items) throws IllegalArgumentException {
        setSlots(items, 0, STORAGE);
    }

    private void setSlots(ItemStack[] items, int base, int length) {
        Preconditions.checkArgument(items.length <= length, "items.length must be <= %s", length);
        for (int i = 0; i < length; i++) {
            setItem(base + i, i < items.length ? items[i] : null);
        }
    }

    @Override
    public ItemStack[] getArmorContents() {
        ItemStack[] result = new ItemStack[4];
        for (int i = 0; i < 4; i++) {
            result[i] = getItem(BOOTS + i);
        }
        return result;
    }

    @Override
    public void setArmorContents(ItemStack[] items) {
        setSlots(items, BOOTS, 4);
    }

    @Override
    public ItemStack[] getExtraContents() {
        return new ItemStack[] {getItem(OFF_HAND)};
    }

    @Override
    public void setExtraContents(ItemStack[] items) {
        setSlots(items, OFF_HAND, 1);
    }

    @Override
    int storageSize() {
        return STORAGE;
    }

    // --- named slots --------------------------------------------------------------------------

    @Override
    public ItemStack getHelmet() {
        return getItem(BOOTS + 3);
    }

    @Override
    public ItemStack getChestplate() {
        return getItem(BOOTS + 2);
    }

    @Override
    public ItemStack getLeggings() {
        return getItem(BOOTS + 1);
    }

    @Override
    public ItemStack getBoots() {
        return getItem(BOOTS);
    }

    @Override
    public void setHelmet(ItemStack item) {
        setItem(BOOTS + 3, item);
    }

    @Override
    public void setChestplate(ItemStack item) {
        setItem(BOOTS + 2, item);
    }

    @Override
    public void setLeggings(ItemStack item) {
        setItem(BOOTS + 1, item);
    }

    @Override
    public void setBoots(ItemStack item) {
        setItem(BOOTS, item);
    }

    @Override
    public ItemStack getItemInMainHand() {
        return server.objects().hand(bridge, player().heldSlot());
    }

    @Override
    public void setItemInMainHand(ItemStack item) {
        setItem(player().heldSlot(), item);
    }

    @Override
    public ItemStack getItemInHand() {
        return getItemInMainHand();
    }

    @Override
    public void setItemInHand(ItemStack item) {
        setItemInMainHand(item);
    }

    @Override
    public ItemStack getItemInOffHand() {
        return server.objects().hand(bridge, OFF_HAND);
    }

    @Override
    public void setItemInOffHand(ItemStack item) {
        setItem(OFF_HAND, item);
    }

    private int slotOf(EquipmentSlot slot) {
        return switch (slot) {
            case HAND -> player().heldSlot();
            case OFF_HAND -> OFF_HAND;
            case FEET -> BOOTS;
            case LEGS -> BOOTS + 1;
            case CHEST -> BOOTS + 2;
            case HEAD -> BOOTS + 3;
            default -> throw new IllegalArgumentException("Not implemented. This is a bug");
        };
    }

    @Override
    public ItemStack getItem(EquipmentSlot slot) {
        Preconditions.checkArgument(slot != null, "slot must not be null");
        return switch (slot) {
            case HAND -> getItemInMainHand();
            case OFF_HAND -> getItemInOffHand();
            default -> {
                ItemStack worn = getItem(slotOf(slot));
                yield worn != null ? worn : server.items().empty();
            }
        };
    }

    @Override
    public void setItem(EquipmentSlot slot, ItemStack item) {
        Preconditions.checkArgument(slot != null, "slot must not be null");
        setItem(slotOf(slot), item);
    }

    @Override
    public int getHeldItemSlot() {
        return player().heldSlot();
    }

    @Override
    public void setHeldItemSlot(int slot) {
        Preconditions.checkArgument(slot >= 0 && slot < 9, "Slot is not between 0 and 8 inclusive");
        player().setHeldSlot(slot);
    }

    @Override
    public HumanEntity getHolder() {
        return (HumanEntity) holder;
    }

    @Override
    public InventoryType getType() {
        return InventoryType.PLAYER;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisPlayerInventory other && bridge.equals(other.bridge);
    }

    @Override
    public int hashCode() {
        return bridge.hashCode();
    }
}
