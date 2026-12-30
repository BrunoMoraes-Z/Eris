// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The id a client acted on, which the packet only resolves to an entity (ADR-071 track A1). */
@Mixin(ServerboundInteractPacket.class)
public interface ServerboundInteractPacketAccess {

    @Accessor("entityId")
    int eris$entityId();
}
