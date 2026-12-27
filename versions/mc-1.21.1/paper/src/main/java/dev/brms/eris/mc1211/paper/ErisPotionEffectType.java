// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffectTypeCategory;

/**
 * A mob effect by registry key (ADR-015: modded effects included). The numeric ids are the legacy
 * ones, and {@code getName} answers Paper's old names for ids 1 to 33 and the full key otherwise.
 */
@SuppressWarnings({"deprecation", "removal"})
final class ErisPotionEffectType extends PotionEffectType {

    /**
     * The vanilla effects in registration order (id = position + 1, as Paper's) with their
     * categories: B beneficial, H harmful, N neutral ({@code MobEffects} of 1.21.1).
     */
    private static final List<String> VANILLA =
            List.of(
                    ("speed:B slowness:H haste:B mining_fatigue:H strength:B instant_health:B "
                                    + "instant_damage:H jump_boost:B nausea:H regeneration:B "
                                    + "resistance:B fire_resistance:B water_breathing:B "
                                    + "invisibility:B blindness:H night_vision:B hunger:H "
                                    + "weakness:H poison:H wither:H health_boost:B absorption:B "
                                    + "saturation:B glowing:N levitation:H luck:B unluck:H "
                                    + "slow_falling:B conduit_power:B dolphins_grace:B "
                                    + "bad_omen:N hero_of_the_village:B darkness:H trial_omen:N "
                                    + "raid_omen:N wind_charged:H weaving:H oozing:H infested:H")
                            .split(" "));

    /** The names of ids 1 to 33 in Paper's {@code CraftPotionEffectType#getName}, in order. */
    private static final List<String> LEGACY_NAMES =
            List.of(
                    ("SPEED SLOW FAST_DIGGING SLOW_DIGGING INCREASE_DAMAGE HEAL HARM JUMP "
                                    + "CONFUSION REGENERATION DAMAGE_RESISTANCE FIRE_RESISTANCE "
                                    + "WATER_BREATHING INVISIBILITY BLINDNESS NIGHT_VISION "
                                    + "HUNGER WEAKNESS POISON WITHER HEALTH_BOOST ABSORPTION "
                                    + "SATURATION GLOWING LEVITATION LUCK UNLUCK SLOW_FALLING "
                                    + "CONDUIT_POWER DOLPHINS_GRACE BAD_OMEN HERO_OF_THE_VILLAGE "
                                    + "DARKNESS")
                            .split(" "));

    private final NamespacedKey key;
    private final Supplier<List<String>> registry;

    /**
     * @param registry the keys of every registered effect, asked only for a modded effect's id
     */
    ErisPotionEffectType(String key, Supplier<List<String>> registry) {
        this.key = NamespacedKey.fromString(key);
        this.registry = registry;
    }

    /**
     * The registry key behind the key {@code PotionEffectType#getByName} derives from a name of
     * {@link #getName}, for example {@code minecraft:slow}; any other key as it is. Paper reroutes
     * that call for plugins ({@code FieldRename#getByName_PotionEffectType}).
     */
    static String currentKey(String id) {
        for (int i = 0; i < LEGACY_NAMES.size(); i++) {
            if (id.equals("minecraft:" + LEGACY_NAMES.get(i).toLowerCase(Locale.ROOT))) {
                String entry = VANILLA.get(i);
                return "minecraft:" + entry.substring(0, entry.indexOf(':'));
            }
        }
        return id;
    }

    /** Position in {@link #VANILLA}, or -1 for a modded effect. */
    private int vanillaIndex() {
        if (key.getNamespace().equals(NamespacedKey.MINECRAFT)) {
            String prefix = key.getKey() + ':';
            for (int i = 0; i < VANILLA.size(); i++) {
                if (VANILLA.get(i).startsWith(prefix)) {
                    return i;
                }
            }
        }
        return -1;
    }

    @Override
    public NamespacedKey getKey() {
        return key;
    }

    @Override
    public PotionEffect createEffect(int duration, int amplifier) {
        return new PotionEffect(
                this, isInstant() ? 1 : (int) (duration * getDurationModifier()), amplifier);
    }

    @Override
    public boolean isInstant() {
        return key.getKey().equals("instant_health")
                || key.getKey().equals("instant_damage")
                || key.getKey().equals("saturation");
    }

    /** Known difference from Paper: a modded effect's category is unknown and reads neutral. */
    @Override
    public PotionEffectTypeCategory getCategory() {
        int index = vanillaIndex();
        if (index < 0) {
            return PotionEffectTypeCategory.NEUTRAL;
        }
        String entry = VANILLA.get(index);
        return switch (entry.charAt(entry.length() - 1)) {
            case 'B' -> PotionEffectTypeCategory.BENEFICIAL;
            case 'H' -> PotionEffectTypeCategory.HARMFUL;
            default -> PotionEffectTypeCategory.NEUTRAL;
        };
    }

    @Override
    public Category getEffectCategory() {
        return Category.valueOf(getCategory().name());
    }

    @Override
    public Color getColor() {
        throw Unsupported.method("PotionEffectType#getColor()");
    }

    @Override
    public double getDurationModifier() {
        return 1.0;
    }

    /**
     * Paper's id for a vanilla effect. A modded effect has none there; it gets one after the
     * vanilla ids, by its place among the sorted modded keys, so it is unique and the same for the
     * same set of mods.
     */
    @Override
    public int getId() {
        int index = vanillaIndex();
        if (index >= 0) {
            return index + 1;
        }
        List<String> modded =
                registry.get().stream()
                        .filter(k -> !k.startsWith(NamespacedKey.MINECRAFT + ':'))
                        .sorted()
                        .toList();
        return VANILLA.size() + 1 + Math.max(modded.indexOf(key.asString()), 0);
    }

    @Override
    public String getName() {
        // As Paper: the pre-1.20.5 names, and the whole key for every later or modded effect.
        int index = vanillaIndex();
        return index >= 0 && index < LEGACY_NAMES.size() ? LEGACY_NAMES.get(index) : key.toString();
    }

    @Override
    public Map<Attribute, AttributeModifier> getEffectAttributes() {
        throw Unsupported.method("PotionEffectType#getEffectAttributes()");
    }

    @Override
    public double getAttributeModifierAmount(Attribute attribute, int effectAmplifier) {
        throw Unsupported.method("PotionEffectType#getAttributeModifierAmount(Attribute, int)");
    }

    @Override
    public String translationKey() {
        return "effect." + key.getNamespace() + "." + key.getKey();
    }

    @Override
    public String getTranslationKey() {
        return translationKey();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisPotionEffectType type && type.key.equals(key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }

    @Override
    public String toString() {
        return "PotionEffectType[" + key + "]";
    }
}
