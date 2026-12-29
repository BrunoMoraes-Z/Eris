// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.bridge.ServerFlow;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.ReloadCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the reload that {@code /reload} and {@code /datapack} start. Reason: it tells the cause
 * of {@code ServerResourcesReloadedEvent} apart from a plugin's or a mod's reload (ADR-070).
 */
@Mixin(value = ReloadCommand.class, priority = 1000)
abstract class ReloadCommandMixin {

    @WrapOperation(
            method = "reloadPacks",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/MinecraftServer;reloadResources(Ljava/util/Collection;)Ljava/util/concurrent/CompletableFuture;"),
            require = 1)
    private static CompletableFuture<Void> eris$commandReload(
            MinecraftServer server,
            Collection<String> packs,
            Operation<CompletableFuture<Void>> original) {
        return PlatformHooks.RELOADED.active()
                ? ServerFlow.asCommandReload(() -> original.call(server, packs))
                : original.call(server, packs);
    }
}
