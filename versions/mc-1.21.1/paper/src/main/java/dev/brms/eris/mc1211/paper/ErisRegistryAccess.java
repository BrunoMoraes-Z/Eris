// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedRegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.bukkit.Keyed;
import org.bukkit.Registry;

/**
 * The service {@code RegistryAccess.registryAccess()} finds through {@code ServiceLoader} (file
 * {@code META-INF/services/io.papermc.paper.registry.RegistryAccess}). Without it {@code Registry}
 * and {@code Enchantment} fail at class initialisation (ADR-020).
 *
 * <p>One table maps every API type that has a registry to its key and its bridge registry id; both
 * entry points ({@code Class} and {@code RegistryKey}) resolve through it and return the same
 * cached instance, so values compare with {@code ==} however a plugin reached the registry. Items,
 * blocks, enchantments, menu types and damage types have real values; interfaces of other
 * registries (variants, trims, patterns, villager types) are identified by key only ({@link
 * KeyedValue}); the rest answer {@code null} for every key until their milestone.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class ErisRegistryAccess extends UnsupportedRegistryAccess {

    /** The API types that have a bridge registry, with their registry id. */
    private static final Map<Class<?>, String> BRIDGE_IDS =
            Map.ofEntries(
                    Map.entry(org.bukkit.inventory.ItemType.class, ItemBridge.ITEMS),
                    Map.entry(org.bukkit.block.BlockType.class, ItemBridge.BLOCKS),
                    Map.entry(org.bukkit.enchantments.Enchantment.class, ItemBridge.ENCHANTMENTS),
                    Map.entry(org.bukkit.inventory.MenuType.class, ItemBridge.MENUS),
                    Map.entry(org.bukkit.damage.DamageType.class, "minecraft:damage_type"),
                    Map.entry(org.bukkit.potion.PotionEffectType.class, "minecraft:mob_effect"),
                    Map.entry(
                            org.bukkit.block.banner.PatternType.class, "minecraft:banner_pattern"),
                    Map.entry(org.bukkit.entity.Cat.Type.class, "minecraft:cat_variant"),
                    Map.entry(org.bukkit.entity.Frog.Variant.class, "minecraft:frog_variant"),
                    Map.entry(org.bukkit.entity.Wolf.Variant.class, "minecraft:wolf_variant"),
                    Map.entry(
                            org.bukkit.entity.Villager.Profession.class,
                            "minecraft:villager_profession"),
                    Map.entry(org.bukkit.entity.Villager.Type.class, "minecraft:villager_type"),
                    Map.entry(org.bukkit.JukeboxSong.class, "minecraft:jukebox_song"),
                    Map.entry(
                            org.bukkit.inventory.meta.trim.TrimMaterial.class,
                            "minecraft:trim_material"),
                    Map.entry(
                            org.bukkit.inventory.meta.trim.TrimPattern.class,
                            "minecraft:trim_pattern"),
                    Map.entry(
                            org.bukkit.map.MapCursor.Type.class, "minecraft:map_decoration_type"));

    /** The registry key of each API type, for the {@code RegistryKey} entry point. */
    private static final Map<RegistryKey<?>, Class<?>> BY_KEY =
            Map.ofEntries(
                    Map.entry(RegistryKey.ITEM, org.bukkit.inventory.ItemType.class),
                    Map.entry(RegistryKey.BLOCK, org.bukkit.block.BlockType.class),
                    Map.entry(RegistryKey.ENCHANTMENT, org.bukkit.enchantments.Enchantment.class),
                    Map.entry(RegistryKey.MENU, org.bukkit.inventory.MenuType.class),
                    Map.entry(RegistryKey.DAMAGE_TYPE, org.bukkit.damage.DamageType.class),
                    Map.entry(RegistryKey.MOB_EFFECT, org.bukkit.potion.PotionEffectType.class),
                    Map.entry(
                            RegistryKey.BANNER_PATTERN, org.bukkit.block.banner.PatternType.class),
                    Map.entry(RegistryKey.CAT_VARIANT, org.bukkit.entity.Cat.Type.class),
                    Map.entry(RegistryKey.FROG_VARIANT, org.bukkit.entity.Frog.Variant.class),
                    Map.entry(RegistryKey.WOLF_VARIANT, org.bukkit.entity.Wolf.Variant.class),
                    Map.entry(
                            RegistryKey.VILLAGER_PROFESSION,
                            org.bukkit.entity.Villager.Profession.class),
                    Map.entry(RegistryKey.VILLAGER_TYPE, org.bukkit.entity.Villager.Type.class),
                    Map.entry(RegistryKey.JUKEBOX_SONG, org.bukkit.JukeboxSong.class),
                    Map.entry(
                            RegistryKey.TRIM_MATERIAL,
                            org.bukkit.inventory.meta.trim.TrimMaterial.class),
                    Map.entry(
                            RegistryKey.TRIM_PATTERN,
                            org.bukkit.inventory.meta.trim.TrimPattern.class),
                    Map.entry(
                            RegistryKey.MAP_DECORATION_TYPE, org.bukkit.map.MapCursor.Type.class));

    private final Map<Class<?>, Registry> registries = new ConcurrentHashMap<>();

    private static ErisServer server() {
        return (ErisServer) org.bukkit.Bukkit.getServer();
    }

    /** Whether {@link #getRegistry(Class)} answers from the game, not with an empty registry. */
    static boolean hasContent(Class<?> type) {
        return BRIDGE_IDS.containsKey(type)
                && (type == org.bukkit.enchantments.Enchantment.class
                        || type == org.bukkit.potion.PotionEffectType.class
                        || type.isInterface());
    }

    @Override
    public Registry getRegistry(Class type) {
        return cached(type, () -> build(type));
    }

    /**
     * Not {@code computeIfAbsent}: the first registry ever built initialises {@code Registry},
     * whose constants come back here, which a {@code ConcurrentHashMap} refuses as a recursive
     * update. The first instance stored wins.
     */
    private Registry cached(Class<?> type, java.util.function.Supplier<Registry> build) {
        Registry known = registries.get(type);
        if (known != null) {
            return known;
        }
        Registry built = build.get();
        Registry first = registries.putIfAbsent(type, built);
        return first == null ? built : first;
    }

    @Override
    public Registry getRegistry(RegistryKey key) {
        Class<?> type = BY_KEY.get(key);
        // An unmapped key (sounds, biomes, ...) is its own empty registry, still one per key.
        return type == null ? cached(key.getClass(), ErisRegistry::empty) : getRegistry(type);
    }

    private static Registry build(Class<?> type) {
        String id = BRIDGE_IDS.get(type);
        if (id == null) {
            return ErisRegistry.empty();
        }
        ErisServer server = server();
        Function<String, Keyed> factory;
        if (type == org.bukkit.inventory.ItemType.class) {
            factory = key -> new ErisItemType(server, key);
        } else if (type == org.bukkit.block.BlockType.class) {
            factory = key -> new ErisBlockType(server, key);
        } else if (type == org.bukkit.enchantments.Enchantment.class) {
            factory = key -> server.items().enchantment(key);
        } else if (type == org.bukkit.inventory.MenuType.class) {
            factory = ErisMenuType::new;
        } else if (type == org.bukkit.potion.PotionEffectType.class) {
            factory = key -> new ErisPotionEffectType(key, () -> server.bridge().items().keys(id));
        } else if (type == org.bukkit.damage.DamageType.class) {
            factory = key -> new ErisDamageType(org.bukkit.NamespacedKey.fromString(key));
        } else if (type.isInterface()) {
            factory = key -> (Keyed) KeyedValue.of(type, key);
        } else {
            return ErisRegistry.empty();
        }
        return new ErisRegistry(server, id, factory);
    }
}
