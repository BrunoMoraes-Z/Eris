// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemTypeInfo;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;

/**
 * The extra constants of {@code org.bukkit.Material}, one per mod item or block (ADR-029 Amendment
 * A, A2). The enum is rewritten at build time ({@code EnumRewriter}) to ask this class for them
 * while it initialises; {@link #publish} must therefore run before anything touches {@code
 * Material}. The hooks never throw: an enum that cannot get its list stays vanilla.
 *
 * <p>This class has no static state derived from {@code Material}, and {@link #publish} must not
 * initialise it.
 */
public final class ModdedMaterials {

    /** One constant to add. */
    public record Entry(String name, NamespacedKey key, int maxStack, int maxDamage) {}

    private static final Entry[] NONE = new Entry[0];

    private static volatile System.Logger logger = System.getLogger("eris");

    /** The keys of the items and blocks registries; null until published, or when unreadable. */
    private static List<String> keys;

    private static Function<String, Optional<ItemTypeInfo>> items;
    private static volatile MaterialNameTable table;

    /** The vanilla keys of an enum that initialised before anything was published. */
    private static Set<String> askedEarly;

    /** Paper's own constants, as handed over by the initialiser. */
    private static volatile Material[] vanilla;

    private static volatile int vanillaCount = Integer.MAX_VALUE;

    private ModdedMaterials() {}

    /**
     * Hands over what the constants are built from. {@code registryKeys} answers the keys of a
     * registry id, as {@code ItemBridge#keys} does, {@code itemFacts} those of an item, as {@code
     * ItemBridge#item} does. {@code serverDirectory} holds the name table; without one nothing is
     * written.
     */
    public static synchronized void publish(
            Function<String, List<String>> registryKeys,
            Function<String, Optional<ItemTypeInfo>> itemFacts,
            Path serverDirectory,
            System.Logger target) {
        logger = target;
        items = itemFacts;
        // Read whatever happens to the keys: saved names of removed mods are resolved from it.
        table =
                MaterialNameTable.read(
                        serverDirectory == null
                                ? null
                                : serverDirectory.resolve(".eris").resolve("material-names.tsv"),
                        target);
        try {
            Set<String> union = new java.util.LinkedHashSet<>(registryKeys.apply("minecraft:item"));
            union.addAll(registryKeys.apply("minecraft:block"));
            keys = List.copyOf(union);
        } catch (Throwable t) {
            keys = null;
            logger.log(
                    System.Logger.Level.ERROR,
                    "Eris cannot read the item and block registries; org.bukkit.Material keeps only"
                            + " its vanilla constants and mods' items stay unnamed for plugins",
                    t);
            return;
        }
        Set<String> early = askedEarly;
        if (early != null && !early.containsAll(keys)) {
            askedEarly = null;
            logger.log(
                    System.Logger.Level.ERROR,
                    "org.bukkit.Material was initialised before the item and block keys were"
                            + " published; it keeps only its vanilla constants and mods' items stay"
                            + " unnamed for plugins. This is an Eris bug");
        }
    }

    /**
     * Initialises {@code Material} now, so that the name table is written and every failure is
     * logged before a plugin loads.
     */
    static void initialise() {
        try {
            Class.forName("org.bukkit.Material", true, ModdedMaterials.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Called by the rewritten {@code Material.$values()} with its vanilla constants. */
    public static synchronized Entry[] materials(Enum<?>[] constants) {
        try {
            vanilla = Arrays.copyOf(constants, constants.length, Material[].class);
            vanillaCount = constants.length;
            Set<String> names = new HashSet<>();
            Set<String> vanillaKeys = new HashSet<>();
            for (Material material : vanilla) {
                names.add(material.name());
                if (!isLegacy(material)) {
                    vanillaKeys.add(material.getKey().toString());
                }
            }
            if (keys == null) {
                askedEarly = vanillaKeys;
                return NONE;
            }
            Set<String> added = new HashSet<>();
            for (String text : keys) {
                NamespacedKey key = NamespacedKey.fromString(text);
                if (key != null && !vanillaKeys.contains(key.toString())) {
                    added.add(key.toString());
                }
            }
            return entries(table.assign(added, names));
        } catch (Throwable t) {
            logger.log(
                    System.Logger.Level.ERROR,
                    "Eris cannot add the modded constants of org.bukkit.Material; it keeps only its"
                            + " vanilla ones",
                    t);
            return NONE;
        }
    }

    @SuppressWarnings("deprecation") // legacy constants have no key
    private static boolean isLegacy(Material material) {
        return material.isLegacy();
    }

    private static Entry[] entries(List<MaterialNameTable.Row> rows) {
        List<Entry> entries = new ArrayList<>(rows.size());
        boolean reported = false;
        for (MaterialNameTable.Row row : rows) {
            int maxStack = 64;
            int maxDamage = 0;
            try {
                Optional<ItemTypeInfo> info = items.apply(row.key());
                if (info.isPresent()) {
                    maxStack = info.get().maxStackSize();
                    maxDamage = info.get().maxDamage();
                }
            } catch (Throwable t) {
                // The game asks the mod's item; a block without an item has no facts at all.
                if (!reported) {
                    reported = true;
                    logger.log(
                            System.Logger.Level.WARNING,
                            "Eris cannot read the facts of the item " + row.key(),
                            t);
                }
            }
            entries.add(
                    new Entry(
                            row.name(),
                            NamespacedKey.fromString(row.key()),
                            maxStack,
                            Math.min(maxDamage, Short.MAX_VALUE)));
        }
        return entries.toArray(Entry[]::new);
    }

    /**
     * What the rewritten {@code MaterialSetTag#getAllPossibleValues()} answers: Paper's constants,
     * legacy ones included, and no mod's. Paper builds its sets by name patterns over this and
     * checks their sizes, which a mod's name would break.
     */
    public static Set<Material> vanillaValues() {
        Material[] own = vanilla;
        return new HashSet<>(Arrays.asList(own != null ? own : Material.values()));
    }

    /** Whether a material is a constant Eris added for a mod's item or block. */
    static boolean isAdded(Material material) {
        return material.ordinal() >= vanillaCount;
    }

    /**
     * The material of a name {@code Material.getMaterial} does not know but the name table does:
     * the constant its key has now, else the placeholder, which keeps the item through a load and a
     * save while the meta names it (A4, rule 2). Null for a name Eris never gave.
     */
    static Material savedMaterial(String name) {
        MaterialNameTable names = table;
        String key = names == null ? null : names.keyOf(name);
        if (key == null) {
            return null;
        }
        Material live = MaterialMapping.materialOf(key);
        return live != null ? live : ErisItems.PLACEHOLDER;
    }
}
