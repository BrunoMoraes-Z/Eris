// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import io.papermc.paper.tag.BaseTag;
import io.papermc.paper.tag.EntitySetTag;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;

/**
 * The extra constants of {@code org.bukkit.entity.EntityType} and {@code org.bukkit.block.Biome}
 * (ADR-057). The two classes are rewritten at build time ({@code EnumRewriter}) to ask this class
 * for them while they initialise; {@link #publish} must therefore run before anything touches
 * either enum. The hooks never throw: an enum that cannot get its list stays vanilla.
 *
 * <p>Publishing and the two constant hooks must not initialise either enum.
 */
public final class ModdedEnums {

    /** One constant to add. */
    public record Entry(String name, NamespacedKey key) {}

    private static final System.Logger FALLBACK = System.getLogger("eris");

    private static volatile System.Logger logger = FALLBACK;

    private static final Source ENTITY_TYPES =
            new Source("minecraft:entity_type", "org.bukkit.entity.EntityType");
    private static final Source BIOMES =
            new Source("minecraft:worldgen/biome", "org.bukkit.block.Biome");

    private ModdedEnums() {}

    /**
     * Hands over the registry keys the enums are built from. {@code registryKeys} answers the keys
     * of a registry id, as {@code ItemBridge#keys} does.
     */
    public static void publish(Function<String, List<String>> registryKeys, System.Logger target) {
        logger = target;
        ENTITY_TYPES.publish(registryKeys);
        BIOMES.publish(registryKeys);
    }

    /** Called by the rewritten {@code EntityType.$values()} with its vanilla constants. */
    public static Entry[] entityTypes(Enum<?>[] vanilla) {
        return ENTITY_TYPES.entries(vanilla);
    }

    /** Called by the rewritten {@code Biome.$values()} with its vanilla constants. */
    public static Entry[] biomes(Enum<?>[] vanilla) {
        return BIOMES.entries(vanilla);
    }

    /**
     * What the rewritten {@code EntityTags} calls instead of {@code EntitySetTag#contains(name)}
     * (ADR-057 section 6): the vanilla constants whose name contains the text. A mod's name is
     * never matched against a pattern, so Paper's size checks still hold.
     */
    public static BaseTag<org.bukkit.entity.EntityType, EntitySetTag> entityTagContains(
            EntitySetTag tag, String text) {
        // The predicate is handed constants, so EntityType is initialised when isAdded is asked.
        return tag.add(
                (Predicate<org.bukkit.entity.EntityType>)
                        type -> !isAdded(type) && type.name().contains(text));
    }

    /**
     * Whether an entity type is a constant Eris added (a mod's), whose API class and flags are not
     * the game's.
     */
    static boolean isAdded(org.bukkit.entity.EntityType type) {
        return type.ordinal() >= ENTITY_TYPES.vanillaCount;
    }

    private static final class Source {

        private final String registry;
        private final String enumName;

        /** The published keys; {@code null} until published. */
        private List<String> keys;

        /** The vanilla keys of an enum that initialised before anything was published. */
        private Set<String> askedEarly;

        private volatile int vanillaCount = Integer.MAX_VALUE;

        private Source(String registry, String enumName) {
            this.registry = registry;
            this.enumName = enumName;
        }

        synchronized void publish(Function<String, List<String>> registryKeys) {
            try {
                keys = List.copyOf(registryKeys.apply(registry));
            } catch (Throwable t) {
                keys = List.of();
                logger.log(
                        System.Logger.Level.ERROR,
                        "Eris cannot read the "
                                + registry
                                + " registry; "
                                + enumName
                                + " keeps only its vanilla constants and modded entries stay"
                                + " unnamed for plugins",
                        t);
                return;
            }
            Set<String> vanilla = askedEarly;
            if (vanilla != null && !vanilla.containsAll(keys)) {
                askedEarly = null;
                logger.log(
                        System.Logger.Level.ERROR,
                        enumName
                                + " was initialised before the "
                                + registry
                                + " keys were published; it keeps only its vanilla constants and"
                                + " modded entries stay unnamed for plugins. This is an Eris bug");
            }
        }

        synchronized Entry[] entries(Enum<?>[] vanilla) {
            vanillaCount = vanilla.length;
            try {
                Set<String> vanillaKeys = new java.util.HashSet<>();
                Set<String> names = new java.util.HashSet<>();
                for (Enum<?> constant : vanilla) {
                    names.add(constant.name());
                    try {
                        vanillaKeys.add(((Keyed) constant).getKey().toString());
                    } catch (IllegalArgumentException e) {
                        // EntityType.UNKNOWN has no key
                    }
                }
                if (keys == null) {
                    askedEarly = vanillaKeys;
                    return new Entry[0];
                }
                return build(keys, vanillaKeys, names);
            } catch (Throwable t) {
                logger.log(
                        System.Logger.Level.ERROR,
                        "Eris cannot add the modded constants of "
                                + enumName
                                + "; it keeps only its vanilla ones",
                        t);
                return new Entry[0];
            }
        }

        /** Sorted by key, so names do not depend on the order mods load in. */
        private Entry[] build(List<String> published, Set<String> vanillaKeys, Set<String> names)
                throws NoSuchAlgorithmException {
            Set<String> vanillaNames = Set.copyOf(names);
            List<Entry> entries = new ArrayList<>();
            for (String text : new TreeSet<>(published)) {
                NamespacedKey key = NamespacedKey.fromString(text);
                if (key == null || vanillaKeys.contains(key.toString())) {
                    continue;
                }
                String name = constantName(key);
                if (names.contains(name)) {
                    String suffixed = name + "_" + hash(key);
                    if (!vanillaNames.contains(name)) {
                        logger.log(
                                System.Logger.Level.WARNING,
                                "Two entries of "
                                        + registry
                                        + " give the constant name "
                                        + name
                                        + "; "
                                        + key
                                        + " is named "
                                        + suffixed);
                    }
                    name = suffixed;
                }
                if (!names.add(name)) {
                    logger.log(
                            System.Logger.Level.WARNING,
                            "No free constant name for " + key + "; plugins see it as unnamed");
                    continue;
                }
                entries.add(new Entry(name, key));
            }
            return entries.toArray(Entry[]::new);
        }
    }

    /** ADR-029 section 2: {@code UPPER(namespace)_UPPER(path)}. */
    static String constantName(NamespacedKey key) {
        String name =
                (key.getNamespace() + "_" + key.getKey())
                        .toUpperCase(Locale.ROOT)
                        .replaceAll("[^A-Z0-9]", "_");
        boolean reserved = name.startsWith("LEGACY_") || Character.isDigit(name.charAt(0));
        return reserved ? "MOD_" + name : name;
    }

    private static String hash(NamespacedKey key) throws NoSuchAlgorithmException {
        byte[] digest =
                MessageDigest.getInstance("SHA-256")
                        .digest(key.toString().getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().withUpperCase().formatHex(digest, 0, 2);
    }
}
