// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BeaconMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071 E6: {@code BeaconActivatedEvent} and {@code BeaconDeactivatedEvent}. The levels are not
 * saved, so a loaded beacon switches on again once its beam is found, as on Paper.
 */
@Mixin(value = BeaconBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class BeaconToggleMixin implements BeaconMixinSupport.Leaving {

    @Shadow int levels;

    /** Whether the beacon was on before this tick's levels (1) or off (-1); 0: nothing to do. */
    @Unique private int eris$was;

    @Unique private boolean eris$left;

    /** Told off for an unload that did not happen: the next count is told as from off. */
    @Unique private boolean eris$off;

    @Override
    public void eris$leaving() {
        this.eris$left = true;
    }

    @Override
    public void eris$kept() {
        this.eris$left = false;
        this.eris$off = true;
    }

    /**
     * Target: the {@code updateBase} call of {@code tick}. Reason: the only place the levels
     * change. It runs every 80 ticks and only notes the change.
     */
    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/BeaconBlockEntity;updateBase(Lnet/minecraft/world/level/Level;III)I"),
            require = 1)
    private static int eris$levels(
            Level level,
            int x,
            int y,
            int z,
            Operation<Integer> original,
            @Local(argsOnly = true) BeaconBlockEntity beacon) {
        if (BeaconMixinSupport.toggle() != null) {
            BeaconToggleMixin self = (BeaconToggleMixin) (Object) beacon;
            self.eris$was = self.levels > 0 && !self.eris$off ? 1 : -1;
            self.eris$off = false;
        }
        return original.call(level, x, y, z);
    }

    /**
     * Target: the end of {@code tick}. Reason: tell the change once the effects and sounds of the
     * tick are done; nothing of the game runs after it, so a handler may break the beacon. Paper
     * tells it a few lines earlier, before the activation sound and its criterion.
     */
    @Inject(method = "tick", at = @At("TAIL"), require = 1)
    private static void eris$told(
            Level level,
            BlockPos pos,
            BlockState state,
            BeaconBlockEntity beacon,
            CallbackInfo info) {
        BeaconToggleMixin self = (BeaconToggleMixin) (Object) beacon;
        int was = self.eris$was;
        if (was == 0) {
            return;
        }
        self.eris$was = 0;
        boolean on = self.levels > 0;
        BeaconMixinSupport.Toggle handler = BeaconMixinSupport.toggle();
        if (on != (was > 0) && handler != null && level instanceof ServerLevel server) {
            handler.toggled(server, pos, on);
        }
    }

    /**
     * Target: {@code setRemoved}. Reason: as Paper 1.21.1, every removal of a beacon's block entity
     * is a deactivation, an active one or not. A chunk unload is told by {@code
     * ChunkMapUnloadMixin} before the removal; the removals of the unload itself are not told,
     * whoever placed the beacon: the chunk no longer counts as loaded, and a handler asked from
     * inside the iteration of the block entities could change them.
     */
    @Inject(method = "setRemoved", at = @At("HEAD"), require = 1)
    private void eris$removed(CallbackInfo info) {
        BeaconMixinSupport.Toggle handler = BeaconMixinSupport.toggle();
        BeaconBlockEntity self = (BeaconBlockEntity) (Object) this;
        if (handler != null
                && !this.eris$left
                && self.getLevel() instanceof ServerLevel server
                && server.isLoaded(self.getBlockPos())) {
            handler.toggled(server, self.getBlockPos(), false);
        }
    }
}
