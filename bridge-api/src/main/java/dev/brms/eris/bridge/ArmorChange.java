// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A piece of armour of a player changed. Main thread; a handler must not retain the instance. */
public record ArmorChange(
        PlayerBridge player, EquipmentSlotKind slot, ItemSnapshot previous, ItemSnapshot current) {

    public ArmorChange {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(current, "current");
    }
}
