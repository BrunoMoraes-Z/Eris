// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedBlockType;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;

/** A block of the registry by key (ADR-020); identity and translation only, until M3's blocks. */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
final class ErisBlockType extends UnsupportedBlockType implements org.bukkit.block.BlockType.Typed {

    private final String key;
    private final NamespacedKey namespacedKey;

    ErisBlockType(ErisServer server, String key) {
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
        throw Unsupported.method("BlockType.Typed#getBlockDataClass()");
    }

    @Override
    public org.bukkit.block.data.BlockData createBlockData(java.util.function.Consumer consumer) {
        throw Unsupported.method("BlockType.Typed#createBlockData(Consumer)");
    }

    @Override
    public org.bukkit.block.data.BlockData createBlockData() {
        throw Unsupported.method("BlockType.Typed#createBlockData()");
    }

    @Override
    public org.bukkit.block.data.BlockData createBlockData(String data) {
        throw Unsupported.method("BlockType.Typed#createBlockData(String)");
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
