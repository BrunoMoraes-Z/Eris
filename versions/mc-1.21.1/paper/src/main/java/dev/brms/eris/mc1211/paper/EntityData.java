// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The data of the block entity behind a typed spawner, skull, banner or sign state, as the tree of
 * its saved tags ({@code dev.brms.eris.bridge.WorldBridge#blockEntityData}).
 *
 * <p>A snapshot holds what the block entity had when the state was made and {@code update} writes
 * all of it, as Paper's {@code CraftBlockEntityState}. A live state ({@code getState(false)}) reads
 * on every call and writes every change at once. A detached state (the meta of an item) has no
 * block.
 */
final class EntityData {

    static final String SPAWNER = "minecraft:mob_spawner";
    static final String SKULL = "minecraft:skull";
    static final String BANNER = "minecraft:banner";
    static final String SIGN = "minecraft:sign";
    static final String BEACON = "minecraft:beacon";
    static final String HANGING_SIGN = "minecraft:hanging_sign";

    private static final java.util.List<String> BEACON_TAKEN_AWAY =
            java.util.List.of("primary_effect", "secondary_effect", "CustomName", "Lock");

    private static final java.util.Set<String> SKULLS =
            java.util.Set.of(
                    "player",
                    "skeleton",
                    "wither_skeleton",
                    "zombie",
                    "creeper",
                    "dragon",
                    "piglin");

    private final ErisBlock block;
    private final String type;
    private final boolean live;
    private final Map<String, Object> tags;
    // Whether the tags were read from a block entity or an item, not made up empty.
    private final boolean found;

    private EntityData(
            ErisBlock block, String type, boolean live, Map<String, Object> tags, boolean found) {
        this.block = block;
        this.type = type;
        this.live = live;
        this.tags = tags;
        this.found = found;
    }

    /** The block entity type behind a vanilla block key, or null when it has no typed data. */
    static String typeOf(String blockKey) {
        if (!blockKey.startsWith("minecraft:")) {
            return null;
        }
        String name = blockKey.substring("minecraft:".length());
        if (name.equals("spawner")) {
            return SPAWNER;
        }
        if (name.equals("beacon")) {
            return BEACON;
        }
        if (name.endsWith("_hanging_sign")) {
            return HANGING_SIGN;
        }
        if (name.endsWith("_sign")) {
            return SIGN;
        }
        if (name.endsWith("_banner")) {
            return BANNER;
        }
        String head = name.replace("_wall_head", "_head").replace("_wall_skull", "_skull");
        if (head.endsWith("_head") || head.endsWith("_skull")) {
            return SKULLS.contains(head.substring(0, head.lastIndexOf('_'))) ? SKULL : null;
        }
        return null;
    }

    /**
     * Refuses a state of a typed block entity off the server thread, as Paper does when the block
     * entity is not there for another thread.
     */
    static void requireTile(ErisBlock block) {
        if (!block.erisServer().isPrimaryThread()) {
            throw new IllegalStateException("Tile is null, asynchronous access? " + block);
        }
    }

    /** Whether data of {@code type} can serve a state of {@code other}. */
    static boolean sameFamily(String type, String other) {
        return type.equals(other)
                || type.endsWith("sign") && other != null && other.endsWith("sign");
    }

    static EntityData capture(ErisBlock block, String blockKey, boolean placed) {
        String type = typeOf(blockKey);
        if (type == null) {
            return null;
        }
        Map<String, Object> read = placed ? read(block, type) : null;
        return new EntityData(
                block, type, false, read == null ? new LinkedHashMap<>() : read, read != null);
    }

    static EntityData live(ErisBlock block, String blockKey) {
        String type = typeOf(blockKey);
        return type == null ? null : new EntityData(block, type, true, null, true);
    }

    /** The data of an item's block state. */
    static EntityData detached(String type, Map<String, Object> tags) {
        return new EntityData(null, type, false, tags, true);
    }

    String type() {
        return type;
    }

    boolean isFound() {
        return found;
    }

    boolean isLive() {
        return live;
    }

    private static Map<String, Object> read(ErisBlock block, String type) {
        if (!type.equals(typeOf(StateData.keyOf(block.stateString())))) {
            return null;
        }
        byte[] bytes =
                block.bridge()
                        .blockEntityData(block.getX(), block.getY(), block.getZ())
                        .orElse(null);
        if (bytes == null) {
            return null;
        }
        try {
            return bytes.length == 0 ? new LinkedHashMap<>() : NbtBytes.read(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The tags to read from; never change them, use {@link #edit}. */
    Map<String, Object> view() {
        if (!live) {
            return tags;
        }
        requireTile(block);
        Map<String, Object> read = read(block, type);
        return read == null ? new LinkedHashMap<>() : read;
    }

    /** Changes the tags: of the snapshot, or at once of the block entity of a live state. */
    void edit(Consumer<Map<String, Object>> change) {
        if (!live) {
            change.accept(tags);
            return;
        }
        AsyncGuard.run(
                block.erisServer(),
                "block entity write",
                () -> {
                    Map<String, Object> current = read(block, type);
                    if (current != null) {
                        change.accept(current);
                        send(StateData.keyOf(block.stateString()), current);
                    }
                });
    }

    /** A detached copy of this data, as {@code BlockState#copy} has. */
    EntityData copy() {
        return new EntityData(block, type, false, ErisDataContainerView.deepCopy(view()), found);
    }

    /** What {@code update} does after the block: writes the snapshot over the block entity. */
    void write(String blockKey) {
        // A head read without an owner has no tags, and still takes the owner off the block.
        boolean ownerless = type.equals(SKULL) && found;
        if (!live
                && block != null
                && (ownerless || !tags.isEmpty())
                && type.equals(typeOf(blockKey))) {
            send(blockKey, tags);
        }
    }

    private void send(String blockKey, Map<String, Object> values) {
        Map<String, Object> out = new LinkedHashMap<>(values);
        if (type.equals(SKULL)) {
            // As Paper, the owner is written to player heads only, and no owner clears it.
            if (blockKey.endsWith("player_head") || blockKey.endsWith("player_wall_head")) {
                out.putIfAbsent("profile", "");
            } else {
                out.remove("profile");
            }
        }
        if (type.equals(BEACON)) {
            // A write keeps an absent key, and a state is a snapshot: absent is taken away.
            for (String key : BEACON_TAKEN_AWAY) {
                out.putIfAbsent(key, "");
            }
        }
        try {
            block.bridge()
                    .setBlockEntityData(
                            block.getX(), block.getY(), block.getZ(), type, NbtBytes.write(out));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // --- tree helpers ------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object value) {
        return value instanceof List<?> list
                ? new ArrayList<>((List<Object>) list)
                : new ArrayList<>();
    }

    /** The integer of a numeric tag, or {@code fallback}. */
    static int number(Map<String, Object> tags, String key, int fallback) {
        return tags.get(key) instanceof Number number ? number.intValue() : fallback;
    }
}
