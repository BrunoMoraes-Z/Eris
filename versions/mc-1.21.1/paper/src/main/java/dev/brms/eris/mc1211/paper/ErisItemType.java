// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemTypeInfo;
import dev.brms.eris.mc1211.paper.generated.UnsupportedItemType;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockType;
import org.bukkit.inventory.ItemStack;

/**
 * An item of the registry by key, vanilla or modded (ADR-020). This is the key-based way for a
 * plugin to reach a modded item: {@code Registry.ITEM.get(key).createItemStack(n)}.
 */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
final class ErisItemType extends UnsupportedItemType
        implements org.bukkit.inventory.ItemType.Typed {

    private final ErisServer server;
    private final String key;
    private final NamespacedKey namespacedKey;

    ErisItemType(ErisServer server, String key) {
        this.server = server;
        this.key = key;
        this.namespacedKey = NamespacedKey.fromString(key);
    }

    private ItemTypeInfo info() {
        return server.items()
                .info(key)
                .orElseThrow(() -> new IllegalStateException("Item " + key + " is not registered"));
    }

    /**
     * Paper's {@code CraftItemType#isRecord} tests the {@code jukebox_playable} default component;
     * the bridge carries no default components, so an item is a record when it is in the {@code
     * minecraft:music_discs} tag (the same set for vanilla items). A modded disc that its mod does
     * not put in that tag is not (known difference).
     */
    @Override
    public boolean isRecord() {
        Material material = MaterialMapping.materialOf(key);
        if (material == null) {
            return false;
        }
        org.bukkit.Tag<Material> discs =
                server.getTag(
                        org.bukkit.Tag.REGISTRY_ITEMS,
                        NamespacedKey.minecraft("music_discs"),
                        Material.class);
        return discs != null && discs.isTagged(material);
    }

    @Override
    public NamespacedKey getKey() {
        return namespacedKey;
    }

    @Override
    public ItemStack createItemStack() {
        return createItemStack(1);
    }

    @Override
    public ItemStack createItemStack(int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be greater than 0");
        }
        ItemSnapshot snapshot =
                server.items()
                        .bridge()
                        .newStack(key, amount)
                        .orElseThrow(() ->
                                new IllegalStateException("Item " + key + " is not registered"));
        return server.items().stack(snapshot);
    }

    @Override
    public org.bukkit.inventory.ItemType.Typed typed() {
        return this;
    }

    @Override
    public Class getItemMetaClass() {
        return org.bukkit.inventory.meta.ItemMeta.class;
    }

    @Override
    public ItemStack createItemStack(java.util.function.Consumer consumer) {
        return createItemStack(1, consumer);
    }

    @Override
    public ItemStack createItemStack(int amount, java.util.function.Consumer consumer) {
        ItemStack stack = createItemStack(amount);
        stack.editMeta(consumer);
        return stack;
    }

    @Override
    public boolean hasBlockType() {
        return info().blockKey() != null;
    }

    @Override
    public BlockType getBlockType() {
        String block = info().blockKey();
        if (block == null) {
            throw new IllegalStateException("The item " + key + " has no block type");
        }
        return org.bukkit.Registry.BLOCK.get(NamespacedKey.fromString(block));
    }

    @Override
    public int getMaxStackSize() {
        return info().maxStackSize();
    }

    @Override
    public short getMaxDurability() {
        return (short) info().maxDamage();
    }

    @Override
    public String getTranslationKey() {
        return info().translationKey();
    }

    @Override
    public String translationKey() {
        return info().translationKey();
    }

    /** The material of this item, or null for a modded item without a constant. */
    @Override
    public Material asMaterial() {
        return MaterialMapping.materialOf(key);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisItemType other && key.equals(other.key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }

    @Override
    public String toString() {
        return "ItemType{" + key + "}";
    }
}
