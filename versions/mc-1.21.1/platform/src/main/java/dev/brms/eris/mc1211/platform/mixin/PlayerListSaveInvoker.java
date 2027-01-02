// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Target: {@code PlayerList#save}. Reason (ADR-072): a plugin writes one player's files now. */
@Mixin(value = PlayerList.class, priority = ProtectionMixinPriority.VALUE)
public interface PlayerListSaveInvoker {

    @Invoker("save")
    void eris$save(ServerPlayer player);
}
