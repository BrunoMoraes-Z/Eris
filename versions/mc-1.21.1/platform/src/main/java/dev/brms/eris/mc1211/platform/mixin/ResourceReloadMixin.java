// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.bridge.ServerFlow;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Target: {@code MinecraftServer#reloadResources}. Reason: {@code ServerResourcesReloadedEvent}
 * fires once a reload succeeded, and NeoForge has no event after it (ADR-070). The returned future
 * is the game's own; the event is a task after it. A failed reload fires nothing.
 */
@Mixin(value = MinecraftServer.class, priority = 1000)
abstract class ResourceReloadMixin {

    @WrapMethod(method = "reloadResources", require = 1)
    private CompletableFuture<Void> eris$reload(
            Collection<String> packs, Operation<CompletableFuture<Void>> original) {
        if (!PlatformHooks.RELOADED.active()) {
            return original.call(packs);
        }
        boolean byCommand = ServerFlow.takeReloadCause();
        CompletableFuture<Void> reload = original.call(packs);
        ServerFlow.afterReload((MinecraftServer) (Object) this, reload, byCommand);
        return reload;
    }
}
