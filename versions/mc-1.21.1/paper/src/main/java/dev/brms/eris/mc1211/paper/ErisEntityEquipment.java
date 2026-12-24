// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedEntityEquipment;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * The equipment of a living entity (ADR-022). Known difference from Paper: a stack read here is a
 * copy, not a live mirror of the slot, so a plugin must set it back after editing it.
 */
@SuppressWarnings({"unchecked", "this-escape"})
public class ErisEntityEquipment extends UnsupportedEntityEquipment {

    private final ErisServer server;
    private final org.bukkit.entity.LivingEntity holder;
    private final LivingEntityBridge bridge;
    private final boolean player;

    protected ErisEntityEquipment(
            ErisServer server, org.bukkit.entity.LivingEntity holder, LivingEntityBridge bridge) {
        this(server, holder, bridge, false);
    }

    /** {@code player}: the behaviour of a player's inventory used as equipment. */
    protected ErisEntityEquipment(
            ErisServer server,
            org.bukkit.entity.LivingEntity holder,
            LivingEntityBridge bridge,
            boolean player) {
        this.server = server;
        this.holder = holder;
        this.bridge = bridge;
        this.player = player;
    }

    private static EquipmentSlotKind kind(EquipmentSlot slot) {
        return switch (slot) {
            case HAND -> EquipmentSlotKind.MAIN_HAND;
            case OFF_HAND -> EquipmentSlotKind.OFF_HAND;
            case FEET -> EquipmentSlotKind.FEET;
            case LEGS -> EquipmentSlotKind.LEGS;
            case CHEST -> EquipmentSlotKind.CHEST;
            case HEAD -> EquipmentSlotKind.HEAD;
            default -> throw new IllegalArgumentException("Not an equipment slot: " + slot);
        };
    }

    @Override
    public ItemStack getItem(EquipmentSlot slot) {
        if (slot == null) {
            throw new IllegalArgumentException("slot");
        }
        AsyncGuard.catchOp(server, "entity equipment");
        ItemSnapshot snapshot = bridge.equipment(kind(slot));
        return player && snapshot.isEmpty() ? null : server.items().stack(snapshot);
    }

    @Override
    public void setItem(EquipmentSlot slot, ItemStack item) {
        setItem(slot, item, false);
    }

    @Override
    public void setItem(EquipmentSlot slot, ItemStack item, boolean silent) {
        if (slot == null) {
            throw new IllegalArgumentException("slot");
        }
        ItemSnapshot snapshot = server.items().snapshotOf(item);
        AsyncGuard.run(
                server,
                "EntityEquipment#setItem",
                () -> {
                    beforeWrite(slot);
                    bridge.setEquipment(kind(slot), snapshot);
                });
    }

    /** A dying player's equipment is part of the inventory the death event is about. */
    private void beforeWrite(EquipmentSlot slot) {
        if (!(bridge instanceof PlayerBridge owner)) {
            return;
        }
        DeathSlots dying = server.objects().dying(owner.inventory());
        if (dying != null) {
            dying.beforeWrite(
                    switch (slot) {
                        case HAND -> owner.heldSlot();
                        case OFF_HAND -> ErisPlayerInventory.OFF_HAND;
                        case FEET -> ErisPlayerInventory.BOOTS;
                        case LEGS -> ErisPlayerInventory.BOOTS + 1;
                        case CHEST -> ErisPlayerInventory.BOOTS + 2;
                        case HEAD -> ErisPlayerInventory.BOOTS + 3;
                        default -> -1;
                    });
        }
    }

    @Override
    public ItemStack getItemInMainHand() {
        return getItem(EquipmentSlot.HAND);
    }

    @Override
    public void setItemInMainHand(ItemStack item) {
        setItem(EquipmentSlot.HAND, item);
    }

    @Override
    public void setItemInMainHand(ItemStack item, boolean silent) {
        setItem(EquipmentSlot.HAND, item, silent);
    }

    @Override
    public ItemStack getItemInOffHand() {
        return getItem(EquipmentSlot.OFF_HAND);
    }

    @Override
    public void setItemInOffHand(ItemStack item) {
        setItem(EquipmentSlot.OFF_HAND, item);
    }

    @Override
    public void setItemInOffHand(ItemStack item, boolean silent) {
        setItem(EquipmentSlot.OFF_HAND, item, silent);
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
    public ItemStack getHelmet() {
        return getItem(EquipmentSlot.HEAD);
    }

    @Override
    public void setHelmet(ItemStack item) {
        setItem(EquipmentSlot.HEAD, item);
    }

    @Override
    public void setHelmet(ItemStack item, boolean silent) {
        setItem(EquipmentSlot.HEAD, item, silent);
    }

    @Override
    public ItemStack getChestplate() {
        return getItem(EquipmentSlot.CHEST);
    }

    @Override
    public void setChestplate(ItemStack item) {
        setItem(EquipmentSlot.CHEST, item);
    }

    @Override
    public void setChestplate(ItemStack item, boolean silent) {
        setItem(EquipmentSlot.CHEST, item, silent);
    }

    @Override
    public ItemStack getLeggings() {
        return getItem(EquipmentSlot.LEGS);
    }

    @Override
    public void setLeggings(ItemStack item) {
        setItem(EquipmentSlot.LEGS, item);
    }

    @Override
    public void setLeggings(ItemStack item, boolean silent) {
        setItem(EquipmentSlot.LEGS, item, silent);
    }

    @Override
    public ItemStack getBoots() {
        return getItem(EquipmentSlot.FEET);
    }

    @Override
    public void setBoots(ItemStack item) {
        setItem(EquipmentSlot.FEET, item);
    }

    @Override
    public void setBoots(ItemStack item, boolean silent) {
        setItem(EquipmentSlot.FEET, item, silent);
    }

    @Override
    public ItemStack[] getArmorContents() {
        return new ItemStack[] {getBoots(), getLeggings(), getChestplate(), getHelmet()};
    }

    @Override
    public void setArmorContents(ItemStack[] items) {
        if (items == null) {
            throw new IllegalArgumentException("items");
        }
        if (items.length != 4) {
            throw new IllegalArgumentException("items must be of length 4");
        }
        setBoots(items[0]);
        setLeggings(items[1]);
        setChestplate(items[2]);
        setHelmet(items[3]);
    }

    @Override
    public void clear() {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot != EquipmentSlot.BODY) {
                setItem(slot, null);
            }
        }
    }

    @Override
    public float getDropChance(EquipmentSlot slot) {
        return player ? 1f : bridge.dropChance(kind(slot));
    }

    @Override
    public void setDropChance(EquipmentSlot slot, float chance) {
        if (player) {
            throw new UnsupportedOperationException("Cannot set drop chance for PlayerInventory");
        }
        AsyncGuard.run(
                server,
                "EntityEquipment#setDropChance",
                () -> bridge.setDropChance(kind(slot), chance));
    }

    @Override
    public float getItemInHandDropChance() {
        return getDropChance(EquipmentSlot.HAND);
    }

    @Override
    public void setItemInHandDropChance(float chance) {
        setDropChance(EquipmentSlot.HAND, chance);
    }

    @Override
    public float getItemInMainHandDropChance() {
        return getDropChance(EquipmentSlot.HAND);
    }

    @Override
    public void setItemInMainHandDropChance(float chance) {
        setDropChance(EquipmentSlot.HAND, chance);
    }

    @Override
    public float getItemInOffHandDropChance() {
        return getDropChance(EquipmentSlot.OFF_HAND);
    }

    @Override
    public void setItemInOffHandDropChance(float chance) {
        setDropChance(EquipmentSlot.OFF_HAND, chance);
    }

    @Override
    public float getHelmetDropChance() {
        return getDropChance(EquipmentSlot.HEAD);
    }

    @Override
    public void setHelmetDropChance(float chance) {
        setDropChance(EquipmentSlot.HEAD, chance);
    }

    @Override
    public float getChestplateDropChance() {
        return getDropChance(EquipmentSlot.CHEST);
    }

    @Override
    public void setChestplateDropChance(float chance) {
        setDropChance(EquipmentSlot.CHEST, chance);
    }

    @Override
    public float getLeggingsDropChance() {
        return getDropChance(EquipmentSlot.LEGS);
    }

    @Override
    public void setLeggingsDropChance(float chance) {
        setDropChance(EquipmentSlot.LEGS, chance);
    }

    @Override
    public float getBootsDropChance() {
        return getDropChance(EquipmentSlot.FEET);
    }

    @Override
    public void setBootsDropChance(float chance) {
        setDropChance(EquipmentSlot.FEET, chance);
    }

    @Override
    public Entity getHolder() {
        return holder;
    }
}
