// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Facts about one registered item, vanilla or modded (ADR-020). Values are the item's defaults; a
 * stack can override the stack size or the maximum damage through components, which the binding
 * reads from the snapshot.
 *
 * @param key the item's registry key
 * @param maxStackSize default stack size, 1 to 99
 * @param maxDamage default maximum damage, 0 when the item is not damageable
 * @param blockKey the key of the block this item places, or {@code null} when it places none
 * @param translationKey the item's translation key, for example {@code item.minecraft.stick}
 */
public record ItemTypeInfo(
        String key, int maxStackSize, int maxDamage, String blockKey, String translationKey) {}
