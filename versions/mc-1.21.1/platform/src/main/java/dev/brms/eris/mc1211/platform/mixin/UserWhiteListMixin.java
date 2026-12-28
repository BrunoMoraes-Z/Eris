// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.bridge.ServerFlow;
import net.minecraft.server.players.StoredUserEntry;
import net.minecraft.server.players.StoredUserList;
import net.minecraft.server.players.UserWhiteList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code StoredUserList#add} and {@code remove(K)}, for the {@code UserWhiteList} alone,
 * which declares neither. Reason: {@code WhitelistStateUpdateEvent} has no NeoForge event, and
 * every edit of the list (commands, plugins and mods) passes here; loading the file does not. Both
 * are cancellable because the methods return nothing and may refuse (ADR-070).
 */
@Mixin(value = StoredUserList.class, priority = 1000)
abstract class UserWhiteListMixin {

    @Inject(
            method = "add(Lnet/minecraft/server/players/StoredUserEntry;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void eris$add(StoredUserEntry<?> entry, CallbackInfo ci) {
        if (PlatformHooks.WHITELIST_ENTRY.active()
                && (Object) this instanceof UserWhiteList
                && entry.getUser() instanceof GameProfile profile
                && !ServerFlow.entry(profile, true)) {
            ci.cancel();
        }
    }

    @Inject(
            method = "remove(Ljava/lang/Object;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void eris$remove(Object user, CallbackInfo ci) {
        if (PlatformHooks.WHITELIST_ENTRY.active()
                && (Object) this instanceof UserWhiteList
                && user instanceof GameProfile profile
                && !ServerFlow.entry(profile, false)) {
            ci.cancel();
        }
    }
}
