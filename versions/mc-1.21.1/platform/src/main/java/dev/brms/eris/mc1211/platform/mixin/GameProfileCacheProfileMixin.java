// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.GameProfileRepository;
import com.mojang.authlib.ProfileLookupCallback;
import dev.brms.eris.mc1211.platform.ProfileMixinSupport;
import java.util.Optional;
import net.minecraft.server.players.GameProfileCache;
import net.minecraft.util.StringUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-070 track N: {@code PreLookupProfileEvent} and {@code LookupProfileEvent} around the game's
 * request for a name. Paper fires them inside its own repository class; a Mixin on authlib could be
 * skipped silently (ADR-008), so this hooks the call of the game.
 */
@Mixin(value = GameProfileCache.class, priority = ProtectionMixinPriority.VALUE)
abstract class GameProfileCacheProfileMixin {

    /**
     * Target: {@code lookupGameProfile} in {@code get(String)}. Reason: the game passes the lowered
     * name on, and Paper's events name it as it was asked for.
     */
    @WrapOperation(
            method = "get(Ljava/lang/String;)Ljava/util/Optional;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/GameProfileCache;lookupGameProfile(Lcom/mojang/authlib/GameProfileRepository;Ljava/lang/String;)Ljava/util/Optional;"))
    private Optional<GameProfile> eris$askedName(
            GameProfileRepository repository,
            String lowered,
            Operation<Optional<GameProfile>> original,
            @Local(argsOnly = true) String asked) {
        if (ProfileMixinSupport.handler() == null) {
            return original.call(repository, lowered);
        }
        String previous = ProfileMixinSupport.asked(asked);
        try {
            return original.call(repository, lowered);
        } finally {
            ProfileMixinSupport.asked(previous);
        }
    }

    /** Target: the repository request in {@code lookupGameProfile}. */
    @WrapOperation(
            method =
                    "lookupGameProfile(Lcom/mojang/authlib/GameProfileRepository;Ljava/lang/String;)Ljava/util/Optional;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/mojang/authlib/GameProfileRepository;findProfilesByNames([Ljava/lang/String;Lcom/mojang/authlib/ProfileLookupCallback;)V"))
    private static void eris$lookup(
            GameProfileRepository repository,
            String[] names,
            ProfileLookupCallback callback,
            Operation<Void> original) {
        ProfileMixinSupport.Handler handler = ProfileMixinSupport.handler();
        if (handler == null || names.length != 1) {
            original.call(repository, names, callback);
            return;
        }
        String asked = ProfileMixinSupport.asked();
        // The asked spelling only when the game can encode it: a non-ASCII letter such as the
        // Kelvin sign lowers to an ASCII one.
        String name =
                asked != null
                                && asked.equalsIgnoreCase(names[0])
                                && StringUtil.isValidPlayerName(asked)
                        ? asked
                        : names[0];
        handler.lookup(name, callback, next -> original.call(repository, names, next));
    }
}
