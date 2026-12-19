// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code MinecraftServer#getServerModName()}. Reason: it is the single place where the
 * server brand is produced (NeoForge returns {@code BrandingControl.getServerBranding()}), so it is
 * where plugin-runtime will later decide the brand. Today the brand stays NeoForge's (ARCHITECTURE
 * 8.2) and the handler is a no-op; the Mixin proves the Mixin chain in production at no cost. The
 * method is called a handful of times per server lifetime, never per tick.
 */
@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {

    @ModifyReturnValue(method = "getServerModName", at = @At("RETURN"), require = 1)
    private String eris$serverBrand(String original) {
        if (!PlatformHooks.BRAND.active()) {
            return original;
        }
        // No plugin changes the brand yet: plugin-runtime will supply it through this hook.
        return original;
    }
}
