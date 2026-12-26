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
 * The persistent data container of a sign, chest or hopper state (ADR-019 Amendment A).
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

    /** The block entity a state was made for; {@code update} writes onto no other. */
    private enum Kind {
        SIGN,
        HANGING_SIGN,
        CHEST,
        TRAPPED_CHEST,
        HOPPER;

        static Kind of(Material type) {
            // A mod's name says nothing about the block entity behind it.
            if (ModdedMaterials.isAdded(type)) {
                return null;
            }
            String name = type.name();
            if (name.endsWith("_HANGING_SIGN")) {
                return HANGING_SIGN;
            }
            if (name.endsWith("_SIGN")) {
                return SIGN;
            }
            return switch (type) {
                case CHEST -> CHEST;
                case TRAPPED_CHEST -> TRAPPED_CHEST;
                case HOPPER -> HOPPER;
                default -> null;
            };
        }
    }

    private final ErisBlock block;
    private final Kind kind;
    private final boolean live;

    // Snapshot only, guarded by this: the bytes read (null when nothing was read), the parsed or
    // changed compound, and whether a plugin changed it.
    private final byte[] captured;
    private Map<String, Object> tags;
    private boolean changed;

    private volatile PersistentDataContainer container;

    private StateData(ErisBlock block, Kind kind, boolean live, byte[] captured) {
        this.block = block;
        this.kind = kind;
        this.live = live;
        this.captured = captured;
    }

    /** A detached copy of what the block entity holds now. */
    static StateData capture(ErisBlock block, Material type, boolean placed) {
        Kind kind = Kind.of(type);
        return new StateData(block, kind, false, placed ? read(block, kind) : null);
    }

    static StateData live(ErisBlock block, Material type) {
        return new StateData(block, Kind.of(type), true, null);
    }

    /** The bytes of the block entity of a kind, or null when there is none at the position. */
    private static byte[] read(ErisBlock block, Kind kind) {
        if (kind == null || Kind.of(block.getType()) != kind) {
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
        if (live) {
            return new StateData(block, kind, false, read(block, kind));
        }
        synchronized (this) {
            StateData copy = new StateData(block, kind, false, captured);
            copy.tags = tags == null ? null : ErisDataContainerView.deepCopy(tags);
            copy.changed = changed;
            return copy;
        }
    }

    PersistentDataContainer container() {
        PersistentDataContainer current = container;
        if (current == null) {
            current = new ErisPersistentDataContainer(live ? new Live() : new Snapshot());
            container = current;
        }
        return current;
    }

    /** What {@code update} does after the block: replaces the data of the block entity. */
    void write(Material type) {
        if (live || kind == null || Kind.of(type) != kind) {
            return;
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
