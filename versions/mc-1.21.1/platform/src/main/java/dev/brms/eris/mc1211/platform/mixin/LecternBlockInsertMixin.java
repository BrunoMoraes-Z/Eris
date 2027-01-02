// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.HandItemMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/** ADR-071 I1: a book put on a lectern ({@code PlayerInsertLecternBookEvent}). */
@Mixin(value = LecternBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class LecternBlockInsertMixin {

    /**
     * Target: {@code placeBook}. Reason: a refusal must leave the book, the block state and the
     * sound alone, and an edited book replaces only what is put in.
     */
    @WrapMethod(method = "placeBook", require = 1)
    private static void eris$placeBook(
            LivingEntity entity,
            Level level,
            BlockPos pos,
            BlockState state,
            ItemStack book,
            Operation<Void> original) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.lecternInsert();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(entity);
        if (asked == null || !(level.getBlockEntity(pos) instanceof LecternBlockEntity)) {
            original.call(entity, level, pos, state, book);
            return;
        }
        ItemStack chosen = handler.lecternInsert(asked, level, pos, book);
        if (chosen == book) {
            original.call(entity, level, pos, state, book);
        } else if (chosen != null) {
            // The hand pays one as always; the lectern gets the plugin's copy.
            book.consume(1, entity);
            original.call(entity, level, pos, state, chosen.copyWithCount(1));
        }
    }
}
