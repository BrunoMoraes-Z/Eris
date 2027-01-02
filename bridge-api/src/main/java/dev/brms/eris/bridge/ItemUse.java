// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The item a living entity is using: eating, drinking, drawing a bow, raising a shield (ADR-072).
 * The item itself is {@link LivingEntityBridge#equipment} of the hand.
 *
 * @param offHand whether the item is in the off hand
 * @param usedTicks how long it has been used
 * @param remainingTicks how long until the use ends by itself
 */
public record ItemUse(boolean offHand, int usedTicks, int remainingTicks) {}
