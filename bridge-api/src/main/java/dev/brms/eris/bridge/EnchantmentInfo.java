// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * An enchantment of the running server. Enchantments are data-driven in 1.21, so the set can
 * include those of data packs and mods (ADR-020).
 *
 * @param key the registry key, for example {@code minecraft:sharpness}
 * @param maxLevel the highest level
 * @param startLevel the lowest level, always 1 in vanilla
 * @param translationKey the translation key, for example {@code enchantment.minecraft.sharpness}
 */
public record EnchantmentInfo(String key, int maxLevel, int startLevel, String translationKey) {}
