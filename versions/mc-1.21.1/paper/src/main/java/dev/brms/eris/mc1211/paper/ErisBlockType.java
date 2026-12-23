// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBlockType;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;

/**
 * A block of the registry by key (ADR-020, ADR-022): identity and the facts of its default state.
 */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
final class ErisBlockType extends UnsupportedBlockType implements org.bukkit.block.BlockType.Typed {

    private final ErisServer server;
    private final String key;
    private final NamespacedKey namespacedKey;

    ErisBlockType(ErisServer server, String key) {
        this.server = server;
        this.key = key;
        this.namespacedKey = NamespacedKey.fromString(key);
    }

    @Override
    public NamespacedKey getKey() {
        return namespacedKey;
    }

    @Override
    public org.bukkit.block.BlockType.Typed typed() {
        return this;
    }

    @Override
    public Class getBlockDataClass() {
        return org.bukkit.block.data.BlockData.class;
    }

    @Override
    public org.bukkit.block.data.BlockData createBlockData(java.util.function.Consumer consumer) {
        throw Unsupported.method("BlockType.Typed#createBlockData(Consumer)");
    }

    @Override
    public org.bukkit.block.data.BlockData createBlockData() {
        return server.blocks().defaultData(key);
    }

    @Override
    public org.bukkit.block.data.BlockData createBlockData(String data) {
        return server.blocks().parse(data == null || data.isEmpty() ? key : data);
    }

    private dev.brms.eris.bridge.BlockTypeInfo info() {
        return server.blocks().info(key).orElseThrow();
    }

    @Override
    public boolean isSolid() {
        return info().solid();
    }

    @Override
    public boolean isOccluding() {
        return info().occluding();
    }

    @Override
    public float getHardness() {
        return info().hardness();
    }

    @Override
    public float getBlastResistance() {
        return info().blastResistance();
    }

    @Override
    public boolean hasItemType() {
        return key.equals("minecraft:air") || info().itemKey() != null;
    }

    @Override
    public org.bukkit.inventory.ItemType getItemType() {
        // As CraftBlockType: air has the air item; a block with no item is an illegal argument.
        if (key.equals("minecraft:air")) {
            return org.bukkit.inventory.ItemType.AIR;
        }
        String item = info().itemKey();
        Preconditions.checkArgument(
                item != null, "The block type %s has no corresponding item type", namespacedKey);
        return org.bukkit.Registry.ITEM.get(NamespacedKey.fromString(item));
    }

    @Override
    public String getTranslationKey() {
        return info().translationKey();
    }

    @Override
    public boolean isEnabledByFeature(org.bukkit.World world) {
        return true;
    }

    @Override
    public boolean isAir() {
        return key.equals("minecraft:air")
                || key.equals("minecraft:cave_air")
                || key.equals("minecraft:void_air");
    }

    @Override
    public Material asMaterial() {
        return MaterialMapping.materialOf(key);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisBlockType other && key.equals(other.key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }

    @Override
    public String toString() {
        return "BlockType{" + key + "}";
    }
}
