// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.phys.AABB;

/** The target tests of the game's dressing behaviours (ADR-071 I5). */
public final class Dressing {

    private Dressing() {}

    public static BlockPos front(BlockSource source) {
        Direction facing = source.state().getValue(DispenserBlock.FACING);
        return source.pos().relative(facing);
    }

    public static AABB frontBox(BlockSource source) {
        return new AABB(front(source));
    }

    /** As {@code ArmorItem#dispenseArmor}: its first target, if the item may go there. */
    public static boolean wears(BlockSource source, ItemStack stack) {
        var targets =
                source.level()
                        .getEntitiesOfClass(
                                LivingEntity.class,
                                frontBox(source),
                                EntitySelector.NO_SPECTATORS.and(
                                        new EntitySelector.MobCanWearArmorEntitySelector(stack)));
        if (targets.isEmpty()) {
            return false;
        }
        LivingEntity first = targets.get(0);
        return stack.canEquip(first.getEquipmentSlotForItem(stack), first);
    }
}
