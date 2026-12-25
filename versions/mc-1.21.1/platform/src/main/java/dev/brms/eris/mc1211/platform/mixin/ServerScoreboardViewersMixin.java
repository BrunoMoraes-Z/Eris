// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ScoreboardMixinSupport;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: every send of {@code ServerScoreboard}. Reason (ADR-058): the server's scoreboard goes to
 * every player, so a player a plugin shows a private scoreboard would see both. There is no event
 * around these sends. While no player looks at a private scoreboard both handlers return at once.
 *
 * <p>There are 13 calls. {@code require = 1} on purpose: a mod that replaces one of them must not
 * stop the server from booting. {@code MixinAudit} counts the wrapped calls and warns, and a
 * GameTest demands all of them.
 */
@Mixin(value = ServerScoreboard.class, priority = 1000)
abstract class ServerScoreboardViewersMixin {

    /**
     * Target: each {@code PlayerList#broadcastAll} call (scores, display slots, objective changes,
     * teams). Reason: leave out the players who look at another scoreboard.
     */
    @WrapWithCondition(
            method = {
                "onScoreChanged(Lnet/minecraft/world/scores/ScoreHolder;"
                        + "Lnet/minecraft/world/scores/Objective;"
                        + "Lnet/minecraft/world/scores/Score;)V",
                "onPlayerRemoved(Lnet/minecraft/world/scores/ScoreHolder;)V",
                "onPlayerScoreRemoved(Lnet/minecraft/world/scores/ScoreHolder;"
                        + "Lnet/minecraft/world/scores/Objective;)V",
                "setDisplayObjective(Lnet/minecraft/world/scores/DisplaySlot;"
                        + "Lnet/minecraft/world/scores/Objective;)V",
                "addPlayerToTeam(Ljava/lang/String;Lnet/minecraft/world/scores/PlayerTeam;)Z",
                "removePlayerFromTeam(Ljava/lang/String;Lnet/minecraft/world/scores/PlayerTeam;)V",
                "onObjectiveChanged(Lnet/minecraft/world/scores/Objective;)V",
                "onTeamAdded(Lnet/minecraft/world/scores/PlayerTeam;)V",
                "onTeamChanged(Lnet/minecraft/world/scores/PlayerTeam;)V",
                "onTeamRemoved(Lnet/minecraft/world/scores/PlayerTeam;)V"
            },
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;"
                                            + "broadcastAll(Lnet/minecraft/network/protocol/Packet;)V"),
            require = 1)
    private boolean eris$broadcast(PlayerList players, Packet<?> packet) {
        return !ScoreboardMixinSupport.viewing()
                || ScoreboardMixinSupport.broadcast((Scoreboard) (Object) this, players, packet);
    }

    /**
     * Target: {@code connection.send} in {@code startTrackingObjective} and {@code
     * stopTrackingObjective}. Reason: the same, for an objective that gets or loses its first slot.
     */
    @WrapWithCondition(
            method = {
                "startTrackingObjective(Lnet/minecraft/world/scores/Objective;)V",
                "stopTrackingObjective(Lnet/minecraft/world/scores/Objective;)V"
            },
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;"
                                            + "send(Lnet/minecraft/network/protocol/Packet;)V"),
            require = 1)
    private boolean eris$send(ServerGamePacketListenerImpl connection, Packet<?> packet) {
        return !ScoreboardMixinSupport.viewing()
                || ScoreboardMixinSupport.sends((Scoreboard) (Object) this, connection);
    }
}
