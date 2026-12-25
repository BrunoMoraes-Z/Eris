// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * The plugin data of one block entity (ADR-019 Amendment A), saved as Paper does in the root
 * compound {@code PublicBukkitValues}.
 *
 * <p>The published compound is never changed: a write replaces the reference, so a read is safe on
 * any thread.
 *
 * <p>Nothing here touches the bridge or asks whether plugins run: the hooks also run on world
 * generation threads and on the last save, after the plugins were disabled.
 */
public final class BlockEntityPluginData {

    private static final String KEY = "PublicBukkitValues";

    private BlockEntityPluginData() {}

    /** The stored data as binary NBT with an empty root name, empty when there is none. */
    public static byte[] read(BlockEntity entity) {
        return PluginDataBytes.write(current(entity));
    }

    /**
     * Parses the form of {@link #read}: {@code null} for no data (zero length or an empty
     * compound).
     *
     * @throws IllegalArgumentException when the bytes are not exactly one compound
     */
    public static CompoundTag parse(byte[] nbt) {
        return PluginDataBytes.parse(nbt, "Block entity");
    }

    /**
     * Replaces the data of {@code entity} with {@code values}, which the caller gives up; {@code
     * null} clears. Server thread only.
     *
     * @return whether the data differs from what was there
     */
    public static boolean replace(BlockEntity entity, CompoundTag values) {
        CompoundTag old = current(entity);
        if (old == null ? values == null : old.equals(values)) {
            return false;
        }
        ((BlockEntityPluginDataCarrier) entity).eris$blockPluginData(values);
        return true;
    }

    /** The end of the two save methods: adds a copy of the data, if there is any. */
    public static void save(BlockEntity entity, CompoundTag tag) {
        CompoundTag current = current(entity);
        if (current != null) {
            tag.put(KEY, current.copy());
        }
    }

    /**
     * The end of the two load methods: the data becomes a copy of the saved compound, as on Paper.
     * Without a compound under the key there is no data afterwards.
     */
    public static void load(BlockEntity entity, CompoundTag tag) {
        CompoundTag values =
                tag.get(KEY) instanceof CompoundTag saved && !saved.isEmpty() ? saved.copy() : null;
        if (values != null || current(entity) != null) {
            ((BlockEntityPluginDataCarrier) entity).eris$blockPluginData(values);
        }
    }

    /**
     * The tag a client gets. Without data it is {@code tag} itself; with data and the key in it, a
     * new compound without the key, because {@code getUpdateTag} of a mod may answer a tag it
     * keeps.
     */
    public static CompoundTag withoutData(BlockEntity entity, CompoundTag tag) {
        if (current(entity) == null || tag == null || !tag.contains(KEY)) {
            return tag;
        }
        CompoundTag filtered = new CompoundTag();
        for (String key : tag.getAllKeys()) {
            if (!key.equals(KEY)) {
                Tag value = tag.get(key);
                filtered.put(key, value);
            }
        }
        return filtered;
    }

    private static CompoundTag current(BlockEntity entity) {
        return ((BlockEntityPluginDataCarrier) entity).eris$blockPluginData();
    }
}
