// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedRegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemType;

/**
 * The service {@code RegistryAccess.registryAccess()} finds through {@code ServiceLoader} (file
 * {@code META-INF/services/io.papermc.paper.registry.RegistryAccess}). Without it {@code Registry}
 * and {@code Enchantment} fail at class initialisation (ADR-020).
 */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
public final class ErisRegistryAccess extends UnsupportedRegistryAccess {

    /** Registries whose values the binding only identifies by key (other milestones fill them). */
    private static final java.util.Map<Class<?>, String> KEYED =
            java.util.Map.ofEntries(
                    java.util.Map.entry(
                            org.bukkit.damage.DamageType.class, "minecraft:damage_type"),
                    java.util.Map.entry(
                            org.bukkit.block.banner.PatternType.class, "minecraft:banner_pattern"),
                    java.util.Map.entry(org.bukkit.entity.Cat.Type.class, "minecraft:cat_variant"),
                    java.util.Map.entry(
                            org.bukkit.entity.Frog.Variant.class, "minecraft:frog_variant"),
                    java.util.Map.entry(
                            org.bukkit.entity.Wolf.Variant.class, "minecraft:wolf_variant"),
                    java.util.Map.entry(
                            org.bukkit.entity.Villager.Profession.class,
                            "minecraft:villager_profession"),
                    java.util.Map.entry(
                            org.bukkit.entity.Villager.Type.class, "minecraft:villager_type"),
                    java.util.Map.entry(org.bukkit.JukeboxSong.class, "minecraft:jukebox_song"),
                    java.util.Map.entry(
                            org.bukkit.inventory.meta.trim.TrimMaterial.class,
                            "minecraft:trim_material"),
                    java.util.Map.entry(
                            org.bukkit.inventory.meta.trim.TrimPattern.class,
                            "minecraft:trim_pattern"),
                    java.util.Map.entry(
                            org.bukkit.map.MapCursor.Type.class, "minecraft:map_decoration_type"));

    private static final java.util.Map<RegistryKey<?>, Class<?>> KEYED_BY_KEY =
            java.util.Map.ofEntries(
                    java.util.Map.entry(RegistryKey.CAT_VARIANT, org.bukkit.entity.Cat.Type.class),
                    java.util.Map.entry(
                            RegistryKey.FROG_VARIANT, org.bukkit.entity.Frog.Variant.class),
                    java.util.Map.entry(
                            RegistryKey.WOLF_VARIANT, org.bukkit.entity.Wolf.Variant.class),
                    java.util.Map.entry(
                            RegistryKey.VILLAGER_PROFESSION,
                            org.bukkit.entity.Villager.Profession.class),
                    java.util.Map.entry(
                            RegistryKey.VILLAGER_TYPE, org.bukkit.entity.Villager.Type.class),
                    java.util.Map.entry(
                            RegistryKey.TRIM_MATERIAL,
                            org.bukkit.inventory.meta.trim.TrimMaterial.class),
                    java.util.Map.entry(
                            RegistryKey.TRIM_PATTERN,
                            org.bukkit.inventory.meta.trim.TrimPattern.class),
                    java.util.Map.entry(
                            RegistryKey.DAMAGE_TYPE, org.bukkit.damage.DamageType.class),
                    java.util.Map.entry(
                            RegistryKey.MAP_DECORATION_TYPE, org.bukkit.map.MapCursor.Type.class));

    /**
     * A registry of values that are only identified by key: each value is a proxy of the API
     * interface whose {@code getKey()} answers and whose other members throw the clear {@link
     * UnsupportedOperationException}. It lets the constants of {@code DamageType}, {@code
     * PatternType} and the like initialise, which plugins such as EssentialsX need at enable time,
     * without pretending to implement them.
     */
    private static ErisRegistry keyed(Class<?> type) {
        String id = KEYED.get(type);
        if (id == null || !type.isInterface()) {
            return ErisRegistry.empty();
        }
        return new ErisRegistry(server(), id, key -> (org.bukkit.Keyed) KeyedValue.of(type, key));
    }

    private static ErisServer server() {
        return (ErisServer) org.bukkit.Bukkit.getServer();
    }

    @Override
    public Registry getRegistry(Class type) {
        if (type == Enchantment.class) {
            ErisServer server = server();
            return new ErisRegistry(
                    server, ItemBridge.ENCHANTMENTS, key -> server.items().enchantment(key));
        }
        if (type == ItemType.class) {
            return items();
        }
        if (type == org.bukkit.block.BlockType.class) {
            return blocks();
        }
        return keyed(type);
    }

    @Override
    public Registry getRegistry(RegistryKey key) {
        if (key == RegistryKey.ITEM) {
            return items();
        }
        if (key == RegistryKey.BLOCK) {
            return blocks();
        }
        if (key == RegistryKey.MENU) {
            ErisServer server = server();
            return new ErisRegistry(server, ItemBridge.MENUS, menu -> new ErisMenuType(menu));
        }
        Class<?> valueType = KEYED_BY_KEY.get(key);
        return valueType == null ? ErisRegistry.empty() : keyed(valueType);
    }

    private static ErisRegistry items() {
        ErisServer server = server();
        return new ErisRegistry(server, ItemBridge.ITEMS, key -> new ErisItemType(server, key));
    }

    private static ErisRegistry blocks() {
        ErisServer server = server();
        return new ErisRegistry(server, ItemBridge.BLOCKS, key -> new ErisBlockType(server, key));
    }
}
