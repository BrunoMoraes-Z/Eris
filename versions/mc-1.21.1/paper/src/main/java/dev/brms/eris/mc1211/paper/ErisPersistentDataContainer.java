// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.util.Map;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** A writable persistent data container (ADR-048). */
final class ErisPersistentDataContainer extends ErisDataContainerView
        implements PersistentDataContainer {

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
        store.update(tags -> {
            if (clear) {
                tags.clear();
            }
            tags.putAll(read);
            return true;
        });
    }
}
