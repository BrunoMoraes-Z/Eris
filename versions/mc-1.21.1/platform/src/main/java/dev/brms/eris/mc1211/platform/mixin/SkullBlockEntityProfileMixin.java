// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.google.common.cache.LoadingCache;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import com.mojang.authlib.yggdrasil.ProfileResult;
import dev.brms.eris.mc1211.platform.ProfileMixinSupport;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-070 track N: {@code PreFillProfileEvent} and {@code FillProfileEvent} around the request a
 * player head makes for its skin, the one place where Paper fires them. Paper passes the profile a
 * name lookup found on to the fill; the game keeps only its id, so it is carried here.
 */
@Mixin(value = SkullBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class SkullBlockEntityProfileMixin {

    /**
     * Target: the id cache lookup of a name lookup in {@code fetchProfileByName}. Its loader runs on
     * this thread, so the found profile reaches {@code fetchProfileById} below.
     */
    @WrapOperation(
            method =
                    "lambda$fetchProfileByName$4(Ljava/util/Optional;)Ljava/util/concurrent/CompletionStage;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/google/common/cache/LoadingCache;getUnchecked(Ljava/lang/Object;)Ljava/lang/Object;"))
    private static Object eris$carryKnown(
            LoadingCache<?, ?> cache,
            Object id,
            Operation<Object> original,
            @Local(argsOnly = true) Optional<GameProfile> found) {
        if (ProfileMixinSupport.handler() == null || found.isEmpty()) {
            return original.call(cache, id);
        }
        GameProfile previous = ProfileMixinSupport.known(found.get());
        try {
            return original.call(cache, id);
        } finally {
            ProfileMixinSupport.known(previous);
        }
    }

    /** Target: the hop to the worker in {@code fetchProfileById}; takes the profile along. */
    @WrapOperation(
            method =
                    "fetchProfileById(Ljava/util/UUID;Lnet/minecraft/server/Services;Ljava/util/function/BooleanSupplier;)Ljava/util/concurrent/CompletableFuture;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Ljava/util/concurrent/CompletableFuture;supplyAsync(Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
    private static CompletableFuture<Object> eris$toWorker(
            Supplier<Object> supplier,
            Executor executor,
            Operation<CompletableFuture<Object>> original) {
        GameProfile known =
                ProfileMixinSupport.handler() == null ? null : ProfileMixinSupport.known();
        if (known == null) {
            return original.call(supplier, executor);
        }
        Supplier<Object> carried =
                () -> {
                    GameProfile previous = ProfileMixinSupport.known(known);
                    try {
                        return supplier.get();
                    } finally {
                        ProfileMixinSupport.known(previous);
                    }
                };
        return original.call(carried, executor);
    }

    /** Target: the session request of {@code fetchProfileById}, on the worker. */
    @WrapOperation(
            method =
                    "lambda$fetchProfileById$5(Ljava/util/function/BooleanSupplier;Lnet/minecraft/server/Services;Ljava/util/UUID;)Ljava/util/Optional;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/mojang/authlib/minecraft/MinecraftSessionService;fetchProfile(Ljava/util/UUID;Z)Lcom/mojang/authlib/yggdrasil/ProfileResult;"))
    private static ProfileResult eris$fill(
            MinecraftSessionService service,
            UUID id,
            boolean requireSecure,
            Operation<ProfileResult> original) {
        ProfileMixinSupport.Handler handler = ProfileMixinSupport.handler();
        if (handler == null) {
            return original.call(service, id, requireSecure);
        }
        GameProfile known = ProfileMixinSupport.known();
        return handler.fill(
                known != null && id.equals(known.getId()) ? known : null,
                id,
                asked -> original.call(service, asked, requireSecure));
    }
}
