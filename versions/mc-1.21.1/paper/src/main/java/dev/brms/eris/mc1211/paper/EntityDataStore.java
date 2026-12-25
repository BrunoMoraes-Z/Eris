// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The persistent data of one entity (ADR-019), kept by the platform as binary NBT. Every call reads
 * the entity again. A write off the server thread is queued as a whole (read, change, write), so it
 * cannot erase what another write stored in between.
 */
final class EntityDataStore implements ErisDataContainerView.Store {

    private static final byte[] NONE = new byte[0];

    private final ErisServer server;
    private final EntityBridge bridge;

    EntityDataStore(ErisServer server, EntityBridge bridge) {
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public Map<String, Object> load() {
        byte[] bytes = bridge.persistentData();
        if (bytes.length == 0) {
            return new LinkedHashMap<>();
        }
        try {
            return NbtBytes.read(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void save(Map<String, Object> tags) {
        try {
            bridge.setPersistentData(tags.isEmpty() ? NONE : NbtBytes.write(tags));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void update(Predicate<Map<String, Object>> change) {
        AsyncGuard.run(
                server,
                "PersistentDataContainer write",
                () -> ErisDataContainerView.Store.super.update(change));
    }

    @Override
    public void check(String name, Object tag) {
        try {
            NbtBytes.write(Map.of(name, tag));
        } catch (IOException e) {
            // For example a string over 65535 bytes, which NBT cannot hold.
            throw new IllegalArgumentException("Cannot store " + name, e);
        }
    }
}
