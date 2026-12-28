// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;
import org.bukkit.Material;
import org.bukkit.persistence.PersistentDataContainer;

/**
 * The persistent data container of a tile state (ADR-019 Amendment A, ADR-063).
 *
 * <p>A snapshot state holds a detached copy of the bytes the block entity had when the state was
 * made, and {@code update} writes all of it, so the last writer wins as on Paper. The bytes are
 * only parsed when a plugin uses the container, and an untouched copy is written back as it was
 * read. A state that could not read any data (no block entity of its kind at the position) writes
 * only what a plugin put into it, never an empty container.
 *
 * <p>A live state ({@code getState(false)}) reads and writes the block entity on every call. A
 * write off the server thread is queued as a whole, and is dropped once the block is of another
 * kind.
 */
public final class StateData {

    private static final byte[] NONE = new byte[0];

    /**
     * The block entity kind behind a block key: the blocks of one vanilla block entity class share
     * it. A mod's name says nothing about its block entity, so each of its blocks is its own kind.
     */
    static String kindOf(String blockKey) {
        if (!blockKey.startsWith("minecraft:")) {
            return blockKey;
        }
        String name = blockKey.substring("minecraft:".length());
        for (String family : FAMILIES) {
            if (name.endsWith(family)) {
                return family;
            }
        }
        return switch (name) {
            case "bee_nest" -> "beehive";
            case "soul_campfire" -> "campfire";
            case "suspicious_sand", "suspicious_gravel" -> "brushable";
            default ->
                    name.endsWith("_head") || name.endsWith("_skull")
                            ? "skull"
                            : name.endsWith("command_block") ? "command_block" : name;
        };
    }

    // Longer suffixes first: a hanging sign is not a sign.
    private static final String[] FAMILIES = {
        "_hanging_sign", "_sign", "shulker_box", "_banner", "_bed", "campfire", "beehive"
    };

    static String keyOf(String state) {
        int bracket = state.indexOf('[');
        return bracket < 0 ? state : state.substring(0, bracket);
    }

    /**
     * Whether the block at the position is still of the kind a state of {@code type} was made for.
     */
    static boolean sameKind(ErisBlock block, Material type) {
        return sameKind(block, type.getKey().toString());
    }

    /** As above for a block key, or for a kind, which {@link #kindOf} leaves as it is. */
    static boolean sameKind(ErisBlock block, String key) {
        return kindOf(keyOf(block.stateString())).equals(kindOf(key));
    }

    private final ErisBlock block;
    private final String kind;
    private final boolean live;

    // The typed data of a spawner, skull, banner or sign; null for the other blocks.
    private final EntityData entity;

    // Snapshot only, guarded by this: the bytes read (null when nothing was read), the parsed or
    // changed compound, and whether a plugin changed it.
    private final byte[] captured;
    private Map<String, Object> tags;
    private boolean changed;

    private volatile PersistentDataContainer container;

    private StateData(
            ErisBlock block, String kind, boolean live, byte[] captured, EntityData entity) {
        this.block = block;
        this.kind = kind;
        this.live = live;
        this.captured = captured;
        this.entity = entity;
    }

    /** A detached copy of what the block entity holds now. */
    static StateData capture(ErisBlock block, String blockKey, boolean placed) {
        String kind = kindOf(blockKey);
        return new StateData(
                block,
                kind,
                false,
                placed ? read(block, kind) : null,
                EntityData.capture(block, blockKey, placed));
    }

    static StateData live(ErisBlock block, String blockKey) {
        return new StateData(block, kindOf(blockKey), true, null, EntityData.live(block, blockKey));
    }

    /** The data of an item's block state: no block, only what the item carries. */
    static StateData detached(String blockKey, EntityData entity) {
        return new StateData(null, kindOf(blockKey), false, null, entity);
    }

    /** The plugin data as tags, unsaved changes included; null for an item's block state. */
    Map<String, Object> pluginTags() {
        if (block == null) {
            return null;
        }
        return parse(live ? read(block, kind) : pending());
    }

    /** The typed data, null for a block that has none. */
    EntityData entity() {
        return entity;
    }

    /** The bytes of the block entity of a kind, or null when there is none at the position. */
    private static byte[] read(ErisBlock block, String kind) {
        if (!kindOf(keyOf(block.stateString())).equals(kind)) {
            return null;
        }
        return block.bridge()
                .blockPersistentData(block.getX(), block.getY(), block.getZ())
                .orElse(null);
    }

    boolean isLive() {
        return live;
    }

    /** A detached state data with the content of this one, as {@code BlockState#copy} has. */
    StateData copy() {
        EntityData typed = entity == null ? null : entity.copy();
        if (live) {
            return new StateData(block, kind, false, read(block, kind), typed);
        }
        synchronized (this) {
            StateData copy = new StateData(block, kind, false, captured, typed);
            copy.tags = tags == null ? null : ErisDataContainerView.deepCopy(tags);
            copy.changed = changed;
            return copy;
        }
    }

    PersistentDataContainer container() {
        PersistentDataContainer current = container;
        if (current == null) {
            ErisDataContainerView.Store store =
                    block == null ? new Item() : live ? new Live() : new Snapshot();
            current = new ErisPersistentDataContainer(store);
            container = current;
        }
        return current;
    }

    /** What {@code update} does after the block: replaces the data of the block entity. */
    void write(String blockKey) {
        if (live || block == null || !kindOf(blockKey).equals(kind)) {
            return;
        }
        if (entity != null) {
            entity.write(blockKey);
        }
        byte[] bytes = pending();
        if (bytes != null) {
            block.bridge().setBlockPersistentData(block.getX(), block.getY(), block.getZ(), bytes);
        }
    }

    private synchronized byte[] pending() {
        if (!changed) {
            return captured;
        }
        if (tags.isEmpty()) {
            // Nothing was read and nothing is left: there is nothing this state may clear.
            return captured == null ? null : NONE;
        }
        return encode(tags);
    }

    private static Map<String, Object> parse(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return new LinkedHashMap<>();
        }
        try {
            return NbtBytes.read(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] encode(Map<String, Object> tags) {
        try {
            return tags.isEmpty() ? NONE : NbtBytes.write(tags);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void checkStorable(String name, Object tag) {
        try {
            NbtBytes.write(Map.of(name, tag));
        } catch (IOException e) {
            // For example a string over 65535 bytes, which NBT cannot hold.
            throw new IllegalArgumentException("Cannot store " + name, e);
        }
    }

    private final class Snapshot implements ErisDataContainerView.Store {

        @Override
        public Map<String, Object> load() {
            synchronized (StateData.this) {
                if (tags == null) {
                    tags = parse(captured);
                }
                return ErisDataContainerView.deepCopy(tags);
            }
        }

        @Override
        public void save(Map<String, Object> value) {
            synchronized (StateData.this) {
                tags = ErisDataContainerView.deepCopy(value);
                changed = true;
            }
        }

        @Override
        public void update(Predicate<Map<String, Object>> change) {
            synchronized (StateData.this) {
                ErisDataContainerView.Store.super.update(change);
            }
        }

        @Override
        public void check(String name, Object tag) {
            checkStorable(name, tag);
        }
    }

    /** The plugin data of an item's block state, kept in its tags. */
    private final class Item implements ErisDataContainerView.Store {

        private static final String KEY = "PublicBukkitValues";

        @Override
        public Map<String, Object> load() {
            Map<String, Object> values = EntityData.map(entity.view().get(KEY));
            return values == null ? new LinkedHashMap<>() : ErisDataContainerView.deepCopy(values);
        }

        @Override
        public void save(Map<String, Object> value) {
            entity.edit(tags -> {
                if (value.isEmpty()) {
                    tags.remove(KEY);
                } else {
                    tags.put(KEY, ErisDataContainerView.deepCopy(value));
                }
            });
        }

        @Override
        public void check(String name, Object tag) {
            checkStorable(name, tag);
        }
    }

    private final class Live implements ErisDataContainerView.Store {

        @Override
        public Map<String, Object> load() {
            return parse(read(block, kind));
        }

        @Override
        public void save(Map<String, Object> value) {
            block.bridge()
                    .setBlockPersistentData(
                            block.getX(), block.getY(), block.getZ(), encode(value));
        }

        @Override
        public void update(Predicate<Map<String, Object>> change) {
            AsyncGuard.run(
                    block.erisServer(),
                    "PersistentDataContainer write",
                    () -> {
                        byte[] bytes = read(block, kind);
                        if (bytes == null) {
                            return;
                        }
                        Map<String, Object> current = parse(bytes);
                        if (change.test(current)) {
                            save(current);
                        }
                    });
        }

        @Override
        public void check(String name, Object tag) {
            checkStorable(name, tag);
        }
    }
}
