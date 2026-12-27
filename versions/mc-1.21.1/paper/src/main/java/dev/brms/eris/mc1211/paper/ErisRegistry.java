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
 * milestone. The effect registry also answers the old effect names (for example {@code
 * minecraft:slow}), because Paper renames them inside {@code getByName} and Eris does not reroute
 * that call.
 */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
final class ErisRegistry extends UnsupportedRegistry {

    private final ErisServer serverOrNull;
    private final String registryId;
    private final Function<String, Keyed> factory;
    private final ConcurrentHashMap<String, Keyed> entries = new ConcurrentHashMap<>();
    private volatile Set<String> keys;

    /** The mob effect registry also answers the old names of the effects. */
    private final boolean factoryIsForEffects;

    ErisRegistry(ErisServer server, String registryId, Function<String, Keyed> factory) {
        this.serverOrNull = server;
        this.registryId = registryId;
        this.factory = factory;
        this.factoryIsForEffects = "minecraft:mob_effect".equals(registryId);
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

    /**
     * Not {@code computeIfAbsent}: the factory may initialise an API class ({@code Enchantment},
     * {@code PotionEffectType}, an interface with constants and default methods) whose static
     * initialiser looks its constants up in this same registry, which a {@code ConcurrentHashMap}
     * refuses as a recursive update, leaving the class unusable until restart. The first instance
     * stored wins, so the constant and every later lookup are the same object.
     */
    private Keyed entry(String id) {
        Keyed known = entries.get(id);
        if (known != null) {
            return known;
        }
        Keyed built = factory.apply(id);
        if (built == null) {
            return null;
        }
        Keyed first = entries.putIfAbsent(id, built);
        return first == null ? built : first;
    }

    @Override
    public Keyed get(NamespacedKey key) {
        String id = key.asString();
        if (factoryIsForEffects && !keys().contains(id)) {
            id = ErisPotionEffectType.currentKey(id);
        }
        if (!keys().contains(id)) {
            return null;
        }
        return entry(id);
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
