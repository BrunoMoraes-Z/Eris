// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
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

    /** A fixed line: Eris asks no update service. */
    private static final com.destroystokyo.paper.util.VersionFetcher VERSION_FETCHER =
            new com.destroystokyo.paper.util.VersionFetcher() {
                @Override
                public long getCacheTime() {
                    return java.util.concurrent.TimeUnit.DAYS.toMillis(1);
                }

                @Override
                public net.kyori.adventure.text.Component getVersionMessage(String serverVersion) {
                    return net.kyori.adventure.text.Component.text(
                            "Eris does not check for new versions.");
                }
            };

    @Override
    public com.destroystokyo.paper.util.VersionFetcher getVersionFetcher() {
        return VERSION_FETCHER;
    }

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

    /**
     * Paper's {@code CraftMagicNumbers#getStatisticCriteriaKey}: the game's custom statistic for an
     * untyped one. A typed one gives a custom name too, which is no statistic of the game; Paper
     * answers the same.
     */
    @Override
    public String getStatisticCriteriaKey(org.bukkit.Statistic statistic) {
        String key =
                statistic.getType() == org.bukkit.Statistic.Type.UNTYPED
                        ? StatisticKeys.custom(statistic)
                        : statistic.getKey().getKey();
        return "minecraft.custom:minecraft." + key;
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
     * Eris (ADR-011). The few names that mean something else today are listed, so that {@link
     * #toLegacy} comes back.
     */
    @SuppressWarnings("deprecation")
    private static org.bukkit.Material modernOf(org.bukkit.Material legacy) {
        if (!legacy.isLegacy()) {
            return legacy;
        }
        String name =
                switch (legacy.name()) {
                    case "LEGACY_MELON_BLOCK" -> "MELON";
                    case "LEGACY_CLAY_BRICK" -> "BRICK";
                    case "LEGACY_FLOWER_POT_ITEM" -> "FLOWER_POT";
                    case "LEGACY_CARROT_ITEM" -> "CARROT";
                    case "LEGACY_POTATO_ITEM" -> "POTATO";
                    case "LEGACY_EMPTY_MAP" -> "MAP";
                    case "LEGACY_NETHER_BRICK_ITEM" -> "NETHER_BRICK";
                    default -> legacy.name().substring("LEGACY_".length());
                };
        org.bukkit.Material modern = org.bukkit.Material.getMaterial(name);
        // A mod's constant named like the rest of a legacy name is not its modern form.
        return modern == null || ModdedMaterials.isAdded(modern) ? org.bukkit.Material.AIR : modern;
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

    /**
     * The legacy constant of a material, which {@code ItemStack#getData} and {@code setData} need:
     * the data classes exist for legacy constants only. By name, air when there is none. Where the
     * same name meant another thing, the answer is the one the pinned Paper jar gives.
     *
     * <p>Known difference from Paper: a material whose legacy name is different (wool and other
     * colours, logs and planks, golden and wooden tools, among others) answers {@code LEGACY_AIR},
     * since the full tables are not part of Eris (ADR-011).
     */
    @Override
    @SuppressWarnings("deprecation")
    public org.bukkit.Material toLegacy(org.bukkit.Material material) {
        if (material == null || material.isLegacy()) {
            return material;
        }
        if (ModdedMaterials.isAdded(material)) {
            return org.bukkit.Material.LEGACY_AIR;
        }
        String name =
                switch (material.name()) {
                    case "MELON" -> "LEGACY_MELON_BLOCK";
                    case "BRICK" -> "LEGACY_CLAY_BRICK";
                    case "FLOWER_POT" -> "LEGACY_FLOWER_POT_ITEM";
                    case "CARROT" -> "LEGACY_CARROT_ITEM";
                    case "POTATO" -> "LEGACY_POTATO_ITEM";
                    case "MAP" -> "LEGACY_EMPTY_MAP";
                    case "NETHER_BRICK" -> "LEGACY_NETHER_BRICK_ITEM";
                    case "PUMPKIN", "PURPLE_SHULKER_BOX" -> "LEGACY_AIR";
                    default -> "LEGACY_" + material.name();
                };
        org.bukkit.Material legacy = org.bukkit.Material.getMaterial(name);
        return legacy != null ? legacy : org.bukkit.Material.LEGACY_AIR;
    }

    /**
     * Saved potion effects and banner patterns are read through this (the API's own map
     * constructors).
     */
    @Override
    public org.bukkit.Keyed get(org.bukkit.Registry registry, org.bukkit.NamespacedKey key) {
        return registry.get(key);
    }

    /**
     * What {@code ItemStack.deserialize} asks. A null answer makes it drop the item, so a name Eris
     * gave to a mod that is now gone answers the placeholder (ADR-029 Amendment A, rule A4).
     */
    @Override
    public org.bukkit.Material getMaterial(String material, int version) {
        com.google.common.base.Preconditions.checkArgument(material != null, "material == null");
        com.google.common.base.Preconditions.checkArgument(
                version <= getDataVersion(), "Newer version! Server downgrades are not supported!");
        org.bukkit.Material known =
                org.bukkit.Material.getMaterial(OldItemNames.today(material, version));
        return known != null ? known : ModdedMaterials.savedMaterial(material);
    }

    @Override
    public String getTranslationKey(org.bukkit.inventory.ItemStack stack) {
        return stack.getTranslationKey();
    }

    /**
     * The game's description id of the type ({@code EntityType#getDescriptionId}), which follows
     * from its key. A mod that overrides the method is not seen here.
     */
    @Override
    public String getTranslationKey(org.bukkit.entity.EntityType type) {
        if (type == org.bukkit.entity.EntityType.UNKNOWN) {
            throw new IllegalArgumentException("UNKNOWN entities do not have translation keys");
        }
        org.bukkit.NamespacedKey key = type.getKey();
        return "entity." + key.getNamespace() + "." + key.getKey().replace('/', '.');
    }

    @Override
    public String getItemTranslationKey(org.bukkit.Material material) {
        return server().items()
                .info(server().items().keyOf(material))
                .map(dev.brms.eris.bridge.ItemTypeInfo::translationKey)
                .orElse(null);
    }

    /**
     * The facts of a potion type, as {@code CraftPotionType} of Paper 1.21.1. A type can be
     * extended or upgraded when the {@code long_} or {@code strong_} variant exists. Its effects
     * are those of the game's potion registry (ADR-048 Amendment A), read when first asked for.
     */
    @Override
    public org.bukkit.potion.PotionType.InternalPotionData getInternalPotionData(
            org.bukkit.NamespacedKey key) {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (org.bukkit.potion.PotionType type : org.bukkit.potion.PotionType.values()) {
            names.add(type.name());
        }
        String name = key.getKey().toUpperCase(java.util.Locale.ROOT);
        return new PotionFacts(
                key.asString(), names.contains("LONG_" + name), names.contains("STRONG_" + name));
    }

    private static final class PotionFacts
            implements org.bukkit.potion.PotionType.InternalPotionData {
        private final String key;
        private final boolean extendable;
        private final boolean upgradeable;

        /** The effects once read; a failed read is not kept. */
        private volatile java.util.List<org.bukkit.potion.PotionEffect> effects;

        PotionFacts(String key, boolean extendable, boolean upgradeable) {
            this.key = key;
            this.extendable = extendable;
            this.upgradeable = upgradeable;
        }

        @Override
        public java.util.List<org.bukkit.potion.PotionEffect> getPotionEffects() {
            java.util.List<org.bukkit.potion.PotionEffect> read = effects;
            if (read == null) {
                read =
                        server().bridge().items().potionEffects(key).orElseThrow().stream()
                                .map(ErisLivingEntity::effect)
                                .toList();
                effects = read;
            }
            return read;
        }

        @Override
        public org.bukkit.potion.PotionEffectType getEffectType() {
            java.util.List<org.bukkit.potion.PotionEffect> read = getPotionEffects();
            return read.isEmpty() ? null : read.get(0).getType();
        }

        @Override
        public boolean isInstant() {
            for (org.bukkit.potion.PotionEffect effect : getPotionEffects()) {
                if (effect.getType().isInstant()) {
                    return true;
                }
            }
            return false;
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
    }

    /**
     * As Paper, gzipped NBT of the stack with its data version. A stack of a mod item, or with a
     * mod component, or one that cannot be written as NBT, keeps the SNBT text of the game (Paper
     * could not read it either way).
     */
    @Override
    public byte[] serializeItem(org.bukkit.inventory.ItemStack stack) {
        ErisServer server = server();
        ItemSnapshot snapshot = server.items().snapshotOf(stack);
        String snbt = server.bridge().items().toSnbt(snapshot);
        if (PaperMetaFormat.isVanilla(snapshot)) {
            try {
                if (Snbt.parse(snbt) instanceof java.util.Map<?, ?> tree) {
                    java.util.Map<String, Object> root = new java.util.LinkedHashMap<>();
                    tree.forEach((key, value) -> root.put((String) key, value));
                    root.put("DataVersion", getDataVersion());
                    return PaperMetaFormat.writeGzip(root);
                }
            } catch (IllegalArgumentException | java.io.IOException e) {
                System.getLogger("eris")
                        .log(System.Logger.Level.WARNING, "Item saved as SNBT text", e);
            }
        }
        return snbt.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Reads Paper's bytes and the SNBT text that earlier builds wrote. */
    @Override
    public org.bukkit.inventory.ItemStack deserializeItem(byte[] data) {
        ErisServer server = server();
        String snbt =
                PaperMetaFormat.isGzip(data)
                        ? paperSnbt(data)
                        : new String(data, java.nio.charset.StandardCharsets.UTF_8);
        return server.bridge()
                .items()
                .fromSnbt(snbt)
                .map(server.items()::stack)
                .orElseThrow(() -> new IllegalArgumentException("Not a serialised item"));
    }

    private String paperSnbt(byte[] data) {
        java.util.Map<String, Object> root = PaperMetaFormat.readGzip(data);
        Object saved = root.remove("DataVersion");
        int version = saved instanceof Number n ? n.intValue() : -1;
        if (version != getDataVersion()) {
            // Upgrading needs the game's data fixers, which the bridge does not offer; reading old
            // data as it is would drop what was renamed since.
            throw new IllegalArgumentException(
                    "Item bytes of data version "
                            + version
                            + " cannot be read; only version "
                            + getDataVersion()
                            + " (Minecraft 1.21.1) is supported");
        }
        return Snbt.write(root);
    }

    @Override
    public org.bukkit.damage.DamageSource.Builder createDamageSourceBuilder(
            org.bukkit.damage.DamageType type) {
        return new ErisDamageSourceBuilder(type);
    }
}
