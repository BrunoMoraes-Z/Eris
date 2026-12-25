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
        Object tag = wrap(type, type.toPrimitive(value, getAdapterContext()));
        Map<String, Object> tags = tags();
        tags.put(key.toString(), tag);
        store.save(tags);
    }

    @Override
    public void remove(NamespacedKey key) {
        require(key, "key");
        Map<String, Object> tags = tags();
        if (tags.remove(key.toString()) != null) {
            store.save(tags);
        }
    }

    @Override
    public void readFromBytes(byte[] bytes, boolean clear) throws IOException {
        require(bytes, "bytes");
        Map<String, Object> read = NbtBytes.read(bytes);
        Map<String, Object> tags = clear ? new java.util.LinkedHashMap<>() : tags();
        tags.putAll(read);
        store.save(tags);
    }
}
