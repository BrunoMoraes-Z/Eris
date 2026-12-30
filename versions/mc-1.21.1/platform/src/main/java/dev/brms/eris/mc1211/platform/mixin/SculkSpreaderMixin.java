// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.SculkSpreader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071: new sculk charge ({@code SculkBloomEvent}). Only charge a catalyst adds: not what world
 * generation or a saved block brings.
 */
@Mixin(value = SculkSpreader.class, priority = ProtectionMixinPriority.VALUE)
abstract class SculkSpreaderMixin {

    /** A full spreader drops a new cursor; Paper does not ask about it. */
    @Unique private static final int ERIS$MAX_CURSORS = 32;

    /**
     * Target: the {@code addCursor} call of {@code SculkSpreader#addCursors}. Reason: ask before
     * the cursor exists, with the charge a plugin may change.
     */
    @WrapOperation(
            method = "addCursors",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/SculkSpreader;addCursor(Lnet/minecraft/world/level/block/SculkSpreader$ChargeCursor;)V"),
            require = 1)
    private void eris$bloom(
            SculkSpreader spreader, SculkSpreader.ChargeCursor cursor, Operation<Void> original) {
        LevelChangeMixinSupport.Sculk handler = LevelChangeMixinSupport.sculk();
        ServerLevel level = handler == null ? null : LevelChangeMixinSupport.sculkLevel();
        if (level == null
                || spreader.isWorldGeneration()
                || spreader.getCursors().size() >= ERIS$MAX_CURSORS) {
            original.call(spreader, cursor);
            return;
        }
        int charge = handler.bloom(level, cursor.getPos(), cursor.getCharge());
        if (charge == cursor.getCharge()) {
            original.call(spreader, cursor);
        } else if (charge >= 0) {
            original.call(spreader, new SculkSpreader.ChargeCursor(cursor.getPos(), charge));
        }
    }
}
