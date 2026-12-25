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

    /** The game's names of the untyped statistics that Bukkit names otherwise (CraftStatistic). */
    private static final java.util.Map<String, String> CUSTOM_STATISTICS =
            java.util.Map.ofEntries(
                    java.util.Map.entry("DROP_COUNT", "drop"),
                    java.util.Map.entry("PLAY_ONE_MINUTE", "play_time"),
                    java.util.Map.entry("CAKE_SLICES_EATEN", "eat_cake_slice"),
                    java.util.Map.entry("CAULDRON_FILLED", "fill_cauldron"),
                    java.util.Map.entry("CAULDRON_USED", "use_cauldron"),
                    java.util.Map.entry("ARMOR_CLEANED", "clean_armor"),
                    java.util.Map.entry("BANNER_CLEANED", "clean_banner"),
                    java.util.Map.entry("BREWINGSTAND_INTERACTION", "interact_with_brewingstand"),
                    java.util.Map.entry("BEACON_INTERACTION", "interact_with_beacon"),
                    java.util.Map.entry("DROPPER_INSPECTED", "inspect_dropper"),
                    java.util.Map.entry("HOPPER_INSPECTED", "inspect_hopper"),
                    java.util.Map.entry("DISPENSER_INSPECTED", "inspect_dispenser"),
                    java.util.Map.entry("NOTEBLOCK_PLAYED", "play_noteblock"),
                    java.util.Map.entry("NOTEBLOCK_TUNED", "tune_noteblock"),
                    java.util.Map.entry("FLOWER_POTTED", "pot_flower"),
                    java.util.Map.entry("TRAPPED_CHEST_TRIGGERED", "trigger_trapped_chest"),
                    java.util.Map.entry("ENDERCHEST_OPENED", "open_enderchest"),
                    java.util.Map.entry("ITEM_ENCHANTED", "enchant_item"),
                    java.util.Map.entry("RECORD_PLAYED", "play_record"),
                    java.util.Map.entry("FURNACE_INTERACTION", "interact_with_furnace"),
                    java.util.Map.entry(
                            "CRAFTING_TABLE_INTERACTION", "interact_with_crafting_table"),
                    java.util.Map.entry("CHEST_OPENED", "open_chest"),
                    java.util.Map.entry("SHULKER_BOX_OPENED", "open_shulker_box"));

    /**
     * Paper's {@code CraftMagicNumbers#getStatisticCriteriaKey}: the game's custom statistic for an
     * untyped one. A typed one gives a custom name too, which is no statistic of the game; Paper
     * answers the same.
     */
    @Override
    public String getStatisticCriteriaKey(org.bukkit.Statistic statistic) {
        String key = statistic.getKey().getKey();
        if (statistic.getType() == org.bukkit.Statistic.Type.UNTYPED) {
            key = CUSTOM_STATISTICS.getOrDefault(statistic.name(), key);
        }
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
     * Eris (ADR-011).
     */
    @SuppressWarnings("deprecation")
    private static org.bukkit.Material modernOf(org.bukkit.Material legacy) {
        if (!legacy.isLegacy()) {
            return legacy;
        }
        org.bukkit.Material modern =
                org.bukkit.Material.getMaterial(legacy.name().substring("LEGACY_".length()));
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

    @Override
    public org.bukkit.Material toLegacy(org.bukkit.Material material) {
        return material;
    }

    /**
     * What {@code ItemStack.deserialize} asks. A null answer makes it drop the item, so a name Eris
     * gave to a mod that is now gone answers the placeholder (ADR-029 Amendment A, rule A4).
     */
    @Override
    public org.bukkit.Material getMaterial(String material, int version) {
        org.bukkit.Material known = org.bukkit.Material.getMaterial(material);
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
