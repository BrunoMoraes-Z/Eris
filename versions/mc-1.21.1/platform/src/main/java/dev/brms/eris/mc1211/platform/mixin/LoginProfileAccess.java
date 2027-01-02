// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: {@code ServerLoginPacketListenerImpl#authenticatedProfile}. Reason (ADR-071 B5): whose
 * connection closed during login; set exactly in the states Paper raises the event for.
 */
@Mixin(value = ServerLoginPacketListenerImpl.class, priority = ProtectionMixinPriority.VALUE)
public interface LoginProfileAccess {

    @Accessor("authenticatedProfile")
    GameProfile eris$authenticatedProfile();
}
