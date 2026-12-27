// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A modifier of an attribute (ADR-066). The key identifies it within one attribute.
 *
 * @param key the modifier's id, a resource location
 * @param amount the amount, read by {@code operation}
 * @param operation how the amount changes the value
 */
public record AttributeModifierInfo(String key, double amount, Operation operation) {

    /** The operations, in the order of the game and of Bukkit. */
    public enum Operation {
        ADD_VALUE,
        ADD_MULTIPLIED_BASE,
        ADD_MULTIPLIED_TOTAL
    }

    public AttributeModifierInfo {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(operation, "operation");
    }
}
