// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * The plugin data of one entity (ADR-019), saved as Paper does in the root compound {@code
 * BukkitValues}. An entity has no holder until it has data.
 *
 * <p>The published compound is never changed: a write replaces the reference, so a read is safe on
 * any thread. A holder is shared by the old and the new object of a respawned player, so clearing
 * empties it and never detaches it.
 *
 * <p>Nothing here touches the bridge or asks whether plugins run: the save and load hooks also run
 * on world generation threads and on the last save, after the plugins were disabled.
 */
public final class EntityPluginData {

    private static final String KEY = "BukkitValues";
    private static final byte[] NONE = new byte[0];

    // What a compound of a given size may allocate while it is read: the accounter charges about 52
    // bytes for each byte of the cheapest input (an empty compound in a list).
    private static final long QUOTA_PER_BYTE = 128;
    private static final long QUOTA_FLOOR = 1L << 20;

    private volatile CompoundTag values;

    private EntityPluginData() {}

    /** The stored data as binary NBT with an empty root name, empty when there is none. */
    public static byte[] read(Entity entity) {
        CompoundTag current = current(entity);
        if (current == null) {
            return NONE;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            NbtIo.write(current, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    /**
     * Parses the form of {@link #read}: {@code null} for no data (zero length or an empty
     * compound).
     *
     * @throws IllegalArgumentException when the bytes are not exactly one compound
     */
    public static CompoundTag parse(byte[] nbt) {
        if (nbt == null) {
            throw new IllegalArgumentException("Entity persistent data is null");
        }
        if (nbt.length == 0) {
            return null;
        }
        CompoundTag parsed;
        ByteArrayInputStream bytes = new ByteArrayInputStream(nbt);
        try {
            parsed =
                    NbtIo.read(
                            new DataInputStream(bytes),
                            NbtAccounter.create(QUOTA_FLOOR + QUOTA_PER_BYTE * nbt.length));
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("Entity persistent data is not a compound tag", e);
        }
        if (bytes.available() != 0) {
            throw new IllegalArgumentException("Bytes after the entity persistent data");
        }
        return parsed.isEmpty() ? null : parsed;
    }

    /**
     * Replaces the data of {@code entity} with {@code values}, which the caller gives up; {@code
     * null} clears. Server thread only.
     */
    public static void replace(Entity entity, CompoundTag values) {
        EntityPluginDataCarrier carrier = (EntityPluginDataCarrier) entity;
        EntityPluginData data = carrier.eris$pluginData();
        if (data == null) {
            if (values == null) {
                return;
            }
            data = new EntityPluginData();
            data.values = values;
            carrier.eris$pluginData(data);
            return;
        }
        data.values = values;
    }

    /** The end of {@code Entity#saveWithoutId}: adds a copy of the data, if there is any. */
    public static void save(Entity entity, CompoundTag tag) {
        CompoundTag current = current(entity);
        if (current != null) {
            tag.put(KEY, current.copy());
        }
    }

    /**
     * The end of {@code Entity#load}: merges a copy of the saved entries over the current ones, key
     * by key as Paper does. Anything but a compound under the key is ignored.
     */
    public static void load(Entity entity, CompoundTag tag) {
        if (!tag.contains(KEY, Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag saved = tag.getCompound(KEY);
        if (saved.isEmpty()) {
            return;
        }
        CompoundTag current = current(entity);
        CompoundTag merged = current == null ? new CompoundTag() : current.copy();
        for (String key : saved.getAllKeys()) {
            merged.put(key, saved.get(key).copy());
        }
        replace(entity, merged);
    }

    /**
     * {@code PlayerEvent.Clone}: the new player of a respawn takes over the holder of the old one.
     * Registered with the highest priority so that other listeners already see the data. The origin
     * goes along too (ADR-051): Paper respawns the same object, so it keeps the first one.
     */
    public static void onPlayerClone(PlayerEvent.Clone event) {
        carryOver(event.getOriginal(), event.getEntity(), PluginService.active());
        EntityOriginData origin = ((EntityPluginDataCarrier) event.getOriginal()).eris$origin();
        if (origin != null) {
            ((EntityPluginDataCarrier) event.getEntity()).eris$origin(origin);
        }
    }

    /**
     * Gives {@code to} the same holder object, not a copy: a plugin may still write through the old
     * player until {@code PlayerRespawnEvent}. {@code writersPossible} creates the holder for that
     * window when the old player has no data yet.
     */
    public static void carryOver(Entity from, Entity to, boolean writersPossible) {
        EntityPluginDataCarrier old = (EntityPluginDataCarrier) from;
        EntityPluginData data = old.eris$pluginData();
        if (data == null) {
            if (!writersPossible) {
                return;
            }
            data = new EntityPluginData();
            old.eris$pluginData(data);
        }
        ((EntityPluginDataCarrier) to).eris$pluginData(data);
    }

    private static CompoundTag current(Entity entity) {
        EntityPluginData data = ((EntityPluginDataCarrier) entity).eris$pluginData();
        return data == null ? null : data.values;
    }
}
