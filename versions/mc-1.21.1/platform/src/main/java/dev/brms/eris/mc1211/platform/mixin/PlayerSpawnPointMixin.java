// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalFloatRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.datafixers.util.Either;
import dev.brms.eris.bridge.SpawnPointSet;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B5: the respawn point of a player, and why it changes. */
@Mixin(value = ServerPlayer.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerSpawnPointMixin {

    /**
     * Target: NeoForge's {@code onPlayerSpawnSet} inside {@code ServerPlayer#setRespawnPosition}.
     * Reason (ADR-071 B5): {@code PlayerSetSpawnEvent} and {@code PlayerSpawnChangeEvent}. Asked
     * after the mods, so a mod that cancelled NeoForge's event wins; what a plugin changed is
     * written to the arguments the game goes on with.
     */
    @WrapOperation(
            method =
                    "setRespawnPosition(Lnet/minecraft/resources/ResourceKey;"
                            + "Lnet/minecraft/core/BlockPos;FZZ)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onPlayerSpawnSet("
                                            + "Lnet/minecraft/world/entity/player/Player;"
                                            + "Lnet/minecraft/resources/ResourceKey;"
                                            + "Lnet/minecraft/core/BlockPos;Z)Z"),
            require = 1)
    private boolean eris$spawnPoint(
            Player player,
            ResourceKey<Level> key,
            BlockPos pos,
            boolean forced,
            Operation<Boolean> original,
            @Local(argsOnly = true) LocalRef<ResourceKey<Level>> dimensionArg,
            @Local(argsOnly = true) LocalRef<BlockPos> positionArg,
            @Local(argsOnly = true) LocalFloatRef angleArg,
            @Local(argsOnly = true, ordinal = 0) LocalBooleanRef forcedArg,
            @Local(argsOnly = true, ordinal = 1) LocalBooleanRef notifyArg) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (hook == null) {
            return original.call(player, key, pos, forced);
        }
        ServerPlayer self = (ServerPlayer) (Object) this;
        // Taken before the mods run: one of them may set a point of its own in there.
        SpawnPointSet.Cause cause = PlayerMomentMixinSupport.takeCause(self);
        if (original.call(player, key, pos, forced)) {
            return true;
        }
        if (PlayerMomentMixinSupport.isCopying() || !PlayerMomentMixinSupport.real(self)) {
            return false;
        }
        PlayerMomentMixinSupport.Spawn change =
                new PlayerMomentMixinSupport.Spawn(
                        key, pos, angleArg.get(), forced, notifyArg.get());
        if (!hook.spawnPoint(self, cause, change)) {
            return true;
        }
        dimensionArg.set(change.dimension);
        positionArg.set(change.position);
        angleArg.set(change.angle);
        forcedArg.set(change.forced);
        notifyArg.set(change.notify);
        return false;
    }

    /**
     * Target: {@code ServerPlayer#copyRespawnPosition}. Reason (ADR-071 B5): NeoForge copies the
     * point to the player object of a respawn; Paper keeps the object, so no event.
     */
    @WrapMethod(
            method = "copyRespawnPosition(Lnet/minecraft/server/level/ServerPlayer;)V",
            require = 1)
    private void eris$copy(ServerPlayer from, Operation<Void> original) {
        if (PlayerMomentMixinSupport.handler() == null) {
            original.call(from);
            return;
        }
        PlayerMomentMixinSupport.copying(1);
        try {
            original.call(from);
        } finally {
            PlayerMomentMixinSupport.copying(-1);
        }
    }

    /**
     * Target: {@code ServerPlayer#startSleepInBed}. Reason (ADR-071 B5): the respawn point it sets
     * has cause {@code BED}.
     */
    @WrapMethod(
            method =
                    "startSleepInBed(Lnet/minecraft/core/BlockPos;)Lcom/mojang/datafixers/util/Either;",
            require = 1)
    private Either<Player.BedSleepingProblem, Unit> eris$bedCause(
            BlockPos at, Operation<Either<Player.BedSleepingProblem, Unit>> original) {
        if (PlayerMomentMixinSupport.handler() == null) {
            return original.call(at);
        }
        ServerPlayer self = (ServerPlayer) (Object) this;
        PlayerMomentMixinSupport.note(self, SpawnPointSet.Cause.BED);
        try {
            return original.call(at);
        } finally {
            PlayerMomentMixinSupport.forget(self);
        }
    }
}
