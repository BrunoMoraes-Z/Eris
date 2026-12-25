// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.EntityTypeInfo;
import io.papermc.paper.tag.BaseTag;
import io.papermc.paper.tag.EntitySetTag;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;

/**
 * The extra constants of {@code org.bukkit.entity.EntityType} and {@code org.bukkit.block.Biome}
 * (ADR-057). The two classes are rewritten at build time ({@code EnumRewriter}) to ask this class
 * for them while they initialise; {@link #publish} must therefore run before anything touches
 * either enum. The hooks never throw: an enum that cannot get its list stays vanilla.
 *
 * <p>Publishing and the two constant hooks must not initialise either enum.
 *
 * <p>The game does not tell what class a mod's entity type builds without creating an entity, so
 * the first entity of a type that gets a wrapper is remembered ({@link #learn}), and answers {@code
 * EntityType#getEntityClass()} and the {@code HORSES} and {@code MINECARTS} tags from then on
 * (section 7).
 */
public final class ModdedEnums {

    /**
     * One constant to add. {@code living} and {@code summonable} are read by the {@code EntityType}
     * constructor only, for {@code isAlive()} and {@code isSpawnable()}.
     */
    public record Entry(String name, NamespacedKey key, boolean living, boolean summonable) {}

    /** What the first entity seen of an added type was. */
    private record Seen(EntityKind kind, Class<? extends Entity> apiClass) {}

    private static final Map<org.bukkit.entity.EntityType, Seen> SEEN = new ConcurrentHashMap<>();

    private static final System.Logger FALLBACK = System.getLogger("eris");

    private static volatile System.Logger logger = FALLBACK;

    private static final Source ENTITY_TYPES =
            new Source("minecraft:entity_type", "org.bukkit.entity.EntityType");
    private static final Source BIOMES =
            new Source("minecraft:worldgen/biome", "org.bukkit.block.Biome");

    private ModdedEnums() {}

    /**
     * Hands over the registry keys the enums are built from. {@code registryKeys} answers the keys
     * of a registry id, as {@code ItemBridge#keys} does, and {@code entityTypes} the facts of an
     * entity type, as {@code ItemBridge#entityType} does.
     */
    public static void publish(
            Function<String, List<String>> registryKeys,
            Function<String, Optional<EntityTypeInfo>> entityTypes,
            System.Logger target) {
        logger = target;
        ENTITY_TYPES.publish(registryKeys, entityTypes);
        BIOMES.publish(registryKeys, null);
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
     * What the rewritten {@code EntityType#getEntityClass()} returns. For an added constant: before
     * an entity of the type was seen, {@code LivingEntity} when the type is living; then the
     * interface of that entity's wrapper, unless it is less specific.
     */
    public static Class<? extends Entity> entityClass(
            org.bukkit.entity.EntityType type, Class<? extends Entity> declared) {
        if (!isAdded(type)) {
            return declared;
        }
        Class<? extends Entity> general = type.isAlive() ? LivingEntity.class : declared;
        Seen seen = SEEN.get(type);
        return seen != null && general.isAssignableFrom(seen.apiClass())
                ? seen.apiClass()
                : general;
    }

    /**
     * Remembers the kind and the wrapper interface of an added type from one of its entities. The
     * first answer stays, so a type cannot flicker. A vanilla type is ignored.
     */
    static void learn(
            org.bukkit.entity.EntityType type, EntityKind kind, Class<? extends Entity> apiClass) {
        if (isAdded(type)) {
            SEEN.putIfAbsent(type, new Seen(kind, apiClass));
        }
    }

    /** The added types learned to be of this kind. */
    static Stream<org.bukkit.entity.EntityType> learned(EntityKind kind) {
        return SEEN.entrySet().stream()
                .filter(entry -> entry.getValue().kind() == kind)
                .map(Map.Entry::getKey);
    }

    /** Whether an added type was learned to be of this kind. */
    static boolean isLearned(org.bukkit.entity.EntityType type, EntityKind kind) {
        Seen seen = type == null ? null : SEEN.get(type);
        return seen != null && seen.kind() == kind;
    }

    /** What the rewritten {@code EntityTags} calls instead of {@code HORSES.lock()}. */
    public static BaseTag<org.bukkit.entity.EntityType, EntitySetTag> lockHorses(EntitySetTag tag) {
        return lockLearned(tag, EntityKind.HORSE);
    }

    /** What the rewritten {@code EntityTags} calls instead of {@code MINECARTS.lock()}. */
    public static BaseTag<org.bukkit.entity.EntityType, EntitySetTag> lockMinecarts(
            EntitySetTag tag) {
        return lockLearned(tag, EntityKind.MINECART);
    }

    /**
     * A locked copy of the tag that also holds the mods' types of this kind (section 7). Paper's
     * size check has already passed on the vanilla members.
     */
    private static BaseTag<org.bukkit.entity.EntityType, EntitySetTag> lockLearned(
            EntitySetTag tag, EntityKind kind) {
        try {
            return new LearnedEntityTag(tag.getKey(), tag.getValues(), kind).lock();
        } catch (Throwable t) {
            logger.log(
                    System.Logger.Level.ERROR,
                    "Eris cannot add mods' entities to the tag "
                            + tag.getKey()
                            + "; it holds only the vanilla ones",
                    t);
            return tag.lock();
        }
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

        /** The facts of the published entity types; empty for biomes. */
        private Map<String, EntityTypeInfo> facts = Map.of();

        /** The vanilla keys of an enum that initialised before anything was published. */
        private Set<String> askedEarly;

        private volatile int vanillaCount = Integer.MAX_VALUE;

        private Source(String registry, String enumName) {
            this.registry = registry;
            this.enumName = enumName;
        }

        synchronized void publish(
                Function<String, List<String>> registryKeys,
                Function<String, Optional<EntityTypeInfo>> entityTypes) {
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
            if (entityTypes != null) {
                facts = facts(keys, entityTypes);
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

        /**
         * Read before the enum initialises, because its constants keep them. A type without facts
         * keeps the defaults of {@link #entry}; only its own answers are wrong.
         */
        private Map<String, EntityTypeInfo> facts(
                List<String> published, Function<String, Optional<EntityTypeInfo>> entityTypes) {
            Map<String, EntityTypeInfo> found = new HashMap<>();
            boolean reported = false;
            for (String key : published) {
                try {
                    entityTypes.apply(key).ifPresent(info -> found.put(key, info));
                } catch (Throwable t) {
                    if (!reported) {
                        reported = true;
                        logger.log(
                                System.Logger.Level.WARNING,
                                "Eris cannot read the facts of the entity type " + key,
                                t);
                    }
                }
            }
            return found;
        }

        /** Without facts a type is not living and may be spawned. */
        private Entry entry(String name, NamespacedKey key) {
            EntityTypeInfo info = facts.get(key.toString());
            return info == null
                    ? new Entry(name, key, false, true)
                    : new Entry(name, key, info.living(), info.summonable());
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
                entries.add(entry(name, key));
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
