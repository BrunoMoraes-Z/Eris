// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedUnsafeValues;
import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.util.function.BooleanSupplier;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * {@code UnsafeValues}: what {@code JavaPlugin} needs while it is constructed, and the item parts
 * ({@code createEmptyStack}, serialisation, translation keys) that Bukkit's stack delegates here.
 */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
public final class ErisUnsafeValues extends UnsupportedUnsafeValues {

    ErisUnsafeValues() {}

    /**
     * Paper's {@code CraftMagicNumbers#getMappingsVersion}, which Spigot-derived plugins read by
     * reflection to choose their NMS mappings (SkinsRestorer's {@code MappingManager}). The class
     * is public so that {@code Method#invoke} from a plugin loader is allowed, as on Paper.
     */
    public String getMappingsVersion() {
        return ErisVersions.MAPPINGS_VERSION;
    }

    @Override
    public io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager
            createPluginLifecycleEventManager(
                    JavaPlugin plugin, BooleanSupplier registrationCheck) {
        return new ErisLifecycleEventManager();
    }

    private final java.util.concurrent.ConcurrentMap<String, PluginClassTransformer> transformers =
            new java.util.concurrent.ConcurrentHashMap<>();

    private volatile boolean legacy = true;
    private volatile boolean reflection = true;

    /**
     * Sets the two switches {@code PaperBinding} resolved once from {@code eris.toml} and the
     * system properties, the same values the plugin loaders use (ADR-017 Amendment D, ruling 4). A
     * server made by the CraftBukkit facade cannot take them in its constructor, so the binding
     * hands them over right after it creates the server, before any plugin class is processed.
     */
    void switches(boolean legacy, boolean reflection) {
        this.legacy = legacy;
        this.reflection = reflection;
        transformers.clear();
    }

    /**
     * The same rewrites Eris applies to every plugin class: the legacy API rewrite (ADR-024) and
     * the reflection redirects (ADR-017 Amendment C), each only when its switch is on. One
     * transformer per plugin name, built once.
     */
    @Override
    public byte[] processClass(
            org.bukkit.plugin.PluginDescriptionFile pdf, String path, byte[] clazz) {
        return transformers
                .computeIfAbsent(
                        pdf.getName(),
                        name ->
                                PluginTransformers.forPlugin(
                                        name, legacy, reflection, System.getLogger("eris")))
                .transform(path, clazz);
    }

    private static ErisServer server() {
        return (ErisServer) org.bukkit.Bukkit.getServer();
    }

    /** The data version of Minecraft 1.21.1. */
    @Override
    public int getDataVersion() {
        return 3955;
    }

    @Override
    public org.bukkit.inventory.ItemStack createEmptyStack() {
        return server().items().empty();
    }

    /**
     * Best effort for the legacy (pre-1.13) materials: {@code LEGACY_STONE} becomes {@code STONE}
     * when a modern constant of that name exists, otherwise air. The legacy data value is ignored
     * (no colour or wood-type mapping): a known difference, since the full tables are not part of
     * Eris (ADR-011).
     */
    @SuppressWarnings("deprecation")
    private static org.bukkit.Material modernOf(org.bukkit.Material legacy) {
        if (!legacy.isLegacy()) {
            return legacy;
        }
        org.bukkit.Material modern =
                org.bukkit.Material.getMaterial(legacy.name().substring("LEGACY_".length()));
        return modern == null ? org.bukkit.Material.AIR : modern;
    }

    @Override
    public org.bukkit.Material fromLegacy(org.bukkit.Material material) {
        return modernOf(material);
    }

    @Override
    @SuppressWarnings("deprecation")
    public org.bukkit.Material fromLegacy(org.bukkit.material.MaterialData data) {
        return modernOf(data.getItemType());
    }

    @Override
    @SuppressWarnings("deprecation")
    public org.bukkit.Material fromLegacy(
            org.bukkit.material.MaterialData data, boolean itemPriority) {
        return modernOf(data.getItemType());
    }

    @Override
    public org.bukkit.Material toLegacy(org.bukkit.Material material) {
        return material;
    }

    @Override
    public org.bukkit.Material getMaterial(String material, int version) {
        return org.bukkit.Material.getMaterial(material);
    }

    @Override
    public String getTranslationKey(org.bukkit.inventory.ItemStack stack) {
        return stack.getTranslationKey();
    }

    @Override
    public String getItemTranslationKey(org.bukkit.Material material) {
        return server().items()
                .info(server().items().keyOf(material))
                .map(dev.brms.eris.bridge.ItemTypeInfo::translationKey)
                .orElse(null);
    }

    /**
     * The facts of a potion type that {@code PotionData} checks: a type can be extended or upgraded
     * when the {@code long_} or {@code strong_} variant exists. Its effects are not provided.
     */
    @Override
    public org.bukkit.potion.PotionType.InternalPotionData getInternalPotionData(
            org.bukkit.NamespacedKey key) {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (org.bukkit.potion.PotionType type : org.bukkit.potion.PotionType.values()) {
            names.add(type.name());
        }
        String name = key.getKey().toUpperCase(java.util.Locale.ROOT);
        boolean extendable = names.contains("LONG_" + name);
        boolean upgradeable = names.contains("STRONG_" + name);
        return new org.bukkit.potion.PotionType.InternalPotionData() {
            @Override
            public org.bukkit.potion.PotionEffectType getEffectType() {
                throw Unsupported.method("PotionType#getEffectType()");
            }

            @Override
            public java.util.List<org.bukkit.potion.PotionEffect> getPotionEffects() {
                throw Unsupported.method("PotionType#getPotionEffects()");
            }

            @Override
            public boolean isInstant() {
                return name.contains("HEALING") || name.contains("HARMING");
            }

            @Override
            public boolean isUpgradeable() {
                return upgradeable;
            }

            @Override
            public boolean isExtendable() {
                return extendable;
            }

            @Override
            public int getMaxLevel() {
                return upgradeable ? 2 : 1;
            }
        };
    }

    @Override
    public byte[] serializeItem(org.bukkit.inventory.ItemStack stack) {
        ErisServer server = server();
        return server.bridge()
                .items()
                .toSnbt(server.items().snapshotOf(stack))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Override
    public org.bukkit.inventory.ItemStack deserializeItem(byte[] data) {
        ErisServer server = server();
        String snbt = new String(data, java.nio.charset.StandardCharsets.UTF_8);
        return server.bridge()
                .items()
                .fromSnbt(snbt)
                .map(server.items()::stack)
                .orElseThrow(() -> new IllegalArgumentException("Not a serialised item"));
    }

    @Override
    public org.bukkit.damage.DamageSource.Builder createDamageSourceBuilder(
            org.bukkit.damage.DamageType type) {
        return new ErisDamageSourceBuilder(type);
    }
}
