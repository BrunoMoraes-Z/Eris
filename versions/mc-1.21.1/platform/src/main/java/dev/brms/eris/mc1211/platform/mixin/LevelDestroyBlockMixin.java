// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BlockDestroyMixinSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * Target: {@code Level#destroyBlock(BlockPos, boolean, Entity, int)}. Reason (ADR-067): Paper's
 * {@code BlockDestroyEvent}, which NeoForge has no event for. The first site asks; the others apply
 * what a plugin changed, each at its own use, and do nothing without a note.
 */
@Mixin(value = Level.class, priority = ProtectionMixinPriority.VALUE)
abstract class LevelDestroyBlockMixin {

    private static final String DESTROY =
            "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z";
    private static final String EFFECT =
            "Lnet/minecraft/world/level/Level;levelEvent(ILnet/minecraft/core/BlockPos;I)V";

    /** Target: the air test. Reason: a refused destroy answers as for air, so it returns false. */
    @ModifyExpressionValue(
            method = DESTROY,
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/level/block/state/BlockState;isAir()Z"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private boolean eris$ask(
            boolean air,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) boolean drop,
            @Local(argsOnly = true) Entity entity,
            @Local BlockState state) {
        BlockDestroyMixinSupport.Handler handler = BlockDestroyMixinSupport.handler();
        if (handler == null || air) {
            return air;
        }
        ServerLevel level = FireMixinSupport.serverLevel((Level) (Object) this);
        return level != null && handler.refused(level, pos, state, drop, entity);
    }

    /** Target: the block of the fire test. Reason: the effect block decides, as on Paper. */
    @ModifyExpressionValue(
            method = DESTROY,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;getBlock()Lnet/minecraft/world/level/block/Block;"),
            require = 1)
    private Block eris$effectBlock(Block block, @Local(argsOnly = true) BlockPos pos) {
        BlockDestroyMixinSupport.Note note =
                BlockDestroyMixinSupport.of((Level) (Object) this, pos);
        return note == null ? block : note.effect().getBlock();
    }

    /** Target: the state id of the break effect. Reason: the plugin's effect block. */
    @ModifyExpressionValue(
            method = DESTROY,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/Block;getId(Lnet/minecraft/world/level/block/state/BlockState;)I"),
            require = 1)
    private int eris$effectId(int id, @Local(argsOnly = true) BlockPos pos) {
        BlockDestroyMixinSupport.Note note =
                BlockDestroyMixinSupport.of((Level) (Object) this, pos);
        return note == null ? id : Block.getId(note.effect());
    }

    /** Target: the break effect. Reason: {@code setPlayEffect(false)}. */
    @WrapWithCondition(method = DESTROY, at = @At(value = "INVOKE", target = EFFECT), require = 1)
    private boolean eris$playEffect(Level level, int type, BlockPos pos, int data) {
        BlockDestroyMixinSupport.Note note = BlockDestroyMixinSupport.of(level, pos);
        return note == null || note.playEffect();
    }

    /** Target: the one read of the drop argument. Reason: {@code setWillDrop}. */
    @ModifyVariable(
            method = DESTROY,
            at = @At("LOAD"),
            slice =
                    @Slice(
                            from = @At(value = "INVOKE", target = EFFECT),
                            to =
                                    @At(
                                            value = "INVOKE",
                                            target =
                                                    "Lnet/minecraft/world/level/block/Block;dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemStack;)V")),
            argsOnly = true,
            require = 1)
    private boolean eris$drop(boolean drop, @Local(argsOnly = true) BlockPos pos) {
        BlockDestroyMixinSupport.Note note =
                BlockDestroyMixinSupport.of((Level) (Object) this, pos);
        return note == null ? drop : note.drop();
    }

    /** Target: the returns. Reason: the note of this destroy ends with it. */
    @ModifyReturnValue(method = DESTROY, at = @At("RETURN"), require = 1)
    private boolean eris$done(boolean destroyed, BlockPos pos, boolean drop, Entity entity, int n) {
        BlockDestroyMixinSupport.done((Level) (Object) this, pos);
        return destroyed;
    }
}
