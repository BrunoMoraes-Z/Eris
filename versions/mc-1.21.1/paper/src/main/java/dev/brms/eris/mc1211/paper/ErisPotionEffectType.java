// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.Locale;
import java.util.Map;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffectTypeCategory;

/**
 * A mob effect by registry key (ADR-015: modded effects included). The legacy numeric id and name
 * of the API's constants (for example {@code SPEED}, {@code INCREASE_DAMAGE}) are the API's own;
 * this type answers the registry key and the category, colour and attribute details Eris does not
 * carry as neutral values.
 */
@SuppressWarnings({"deprecation", "removal"})
final class ErisPotionEffectType extends PotionEffectType {

    private final NamespacedKey key;

    ErisPotionEffectType(String key) {
        this.key = NamespacedKey.fromString(key);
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

    @Override
    public PotionEffectTypeCategory getCategory() {
        throw Unsupported.method("PotionEffectType#getCategory()");
    }

    @Override
    public Category getEffectCategory() {
        throw Unsupported.method("PotionEffectType#getEffectCategory()");
    }

    @Override
    public Color getColor() {
        throw Unsupported.method("PotionEffectType#getColor()");
    }

    @Override
    public double getDurationModifier() {
        return 1.0;
    }

    @Override
    public int getId() {
        throw Unsupported.method("PotionEffectType#getId()");
    }

    @Override
    public String getName() {
        return key.getKey().toUpperCase(Locale.ROOT);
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
