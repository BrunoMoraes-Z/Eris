// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedRegistry;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Stream;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;

/**
 * A registry backed by the bridge's key list (ADR-020). Entries are created on first lookup and
 * cached, so a registry of 1500 items costs one object per item a plugin touches. A registry
 * without a bridge registry id is empty: it answers {@code null} for every key instead of failing,
 * so {@code Registry}'s static initialiser, which asks for about twenty registries, completes.
 *
 * <p>Known difference from Paper: only the registries of items, blocks and enchantments have
 * content; the others (biomes, sounds' newer forms, villager types, ...) are empty until their
 * milestone.
 */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
final class ErisRegistry extends UnsupportedRegistry {

    private final ErisServer serverOrNull;
    private final String registryId;
    private final Function<String, Keyed> factory;
    private final ConcurrentHashMap<String, Keyed> entries = new ConcurrentHashMap<>();
    private volatile Set<String> keys;

    ErisRegistry(ErisServer server, String registryId, Function<String, Keyed> factory) {
        this.serverOrNull = server;
        this.registryId = registryId;
        this.factory = factory;
    }

    static ErisRegistry empty() {
        return new ErisRegistry(null, null, key -> null);
    }

    private Set<String> keys() {
        Set<String> known = keys;
        if (known == null) {
            known =
                    registryId == null
                            ? Set.of()
                            : new LinkedHashSet<>(serverOrNull.bridge().items().keys(registryId));
            keys = known;
        }
        return known;
    }

    @Override
    public Keyed get(NamespacedKey key) {
        String id = key.asString();
        if (!keys().contains(id)) {
            return null;
        }
        return entry(id);
    }

    /**
     * Not {@code computeIfAbsent}: making the first value of a type initialises the API class,
     * whose constants ask this registry again (a saved potion effect can be the first to do so).
     */
    private Keyed entry(String id) {
        Keyed value = entries.get(id);
        if (value == null) {
            Keyed made = factory.apply(id);
            value = made == null ? null : entries.putIfAbsent(id, made);
            if (value == null) {
                value = made;
            }
        }
        return value;
    }

    @Override
    public Keyed getOrThrow(NamespacedKey key) {
        Keyed value = get(key);
        if (value == null) {
            throw new java.util.NoSuchElementException(
                    "No value for key " + key + " in registry " + registryId);
        }
        return value;
    }

    @Override
    public Stream stream() {
        List<Keyed> all = new ArrayList<>(keys().size());
        for (String key : keys()) {
            all.add(entry(key));
        }
        return all.stream();
    }

    @Override
    public Iterator iterator() {
        return stream().iterator();
    }
}
