// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** The equipment of a mod machine: copies, and writes are ignored (ADR-040). */
final class ErisMachineEquipment extends ErisEntityEquipment {

    ErisMachineEquipment(ErisServer server, LivingEntity holder, LivingEntityBridge bridge) {
        super(server, holder, bridge, true);
    }

    // Every other setter of the base class ends in one of these two.

    @Override
    public void setItem(EquipmentSlot slot, ItemStack item, boolean silent) {}

    @Override
    public void setDropChance(EquipmentSlot slot, float chance) {}
}
