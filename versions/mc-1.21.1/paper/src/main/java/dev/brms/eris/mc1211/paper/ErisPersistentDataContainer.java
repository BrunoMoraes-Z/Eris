// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** A writable persistent data container (ADR-048). */
final class ErisPersistentDataContainer extends ErisDataContainerView
        implements PersistentDataContainer {

    /**
     * How many compounds and lists a plugin may nest, the container itself included. The game
     * refuses to read more than 512 levels, counted from the root of the chunk or player file, and
     * the container sits under entities, passengers, inventories and item components there. Paper
     * has no limit of its own.
     */
    static final int MAX_DEPTH = 128;

    ErisPersistentDataContainer(Store store) {
        super(store);
    }

    @Override
    public <P, C> void set(NamespacedKey key, PersistentDataType<P, C> type, C value) {
        require(key, "key");
        require(type, "type");
        require(value, "value");
        // The plugin's data type runs here, on the calling thread; only the write may be queued.
        Object tag = wrap(type, type.toPrimitive(value, getAdapterContext()));
        String name = key.toString();
        if (nestsTooDeep(tag, MAX_DEPTH - 1)) {
            throw new IllegalArgumentException(tooDeep(name));
        }
        store.check(name, tag);
        store.update(tags -> {
            tags.put(name, tag);
            return true;
        });
    }

    @Override
    public void remove(NamespacedKey key) {
        require(key, "key");
        String name = key.toString();
        store.update(tags -> tags.remove(name) != null);
    }

    @Override
    public void readFromBytes(byte[] bytes, boolean clear) throws IOException {
        require(bytes, "bytes");
        Map<String, Object> read = NbtBytes.read(bytes);
        for (Map.Entry<String, Object> entry : read.entrySet()) {
            if (nestsTooDeep(entry.getValue(), MAX_DEPTH - 1)) {
                throw new IOException(tooDeep(entry.getKey()));
            }
        }
        store.update(tags -> {
            if (clear) {
                tags.clear();
            }
            tags.putAll(read);
            return true;
        });
    }

    /** Whether a tag holds more than {@code room} levels of compounds and lists. */
    static boolean nestsTooDeep(Object tag, int room) {
        Iterable<?> children;
        if (tag instanceof Map<?, ?> map) {
            children = map.values();
        } else if (tag instanceof List<?> list) {
            children = list;
        } else {
            return false;
        }
        if (room == 0) {
            return true;
        }
        for (Object child : children) {
            if (nestsTooDeep(child, room - 1)) {
                return true;
            }
        }
        return false;
    }

    static String tooDeep(String name) {
        return "Cannot store "
                + name
                + ": persistent data may nest at most "
                + MAX_DEPTH
                + " containers and lists";
    }
}
