// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.ScoreboardMixinSupport;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/**
 * A plugin's scoreboard (ADR-058). It extends the plain {@link Scoreboard}, not {@code
 * ServerScoreboard}: nothing saves it, mods that hook the server's scoreboard do not see it, and it
 * sends to its viewers only, tracking objectives as the server's does (an objective is sent with
 * its first slot, its scores only while it has one).
 *
 * <p>No {@code on...} method calls {@code super}: those bodies are empty in the game and mods
 * (Lootr) hang their hooks there. The two team membership methods have real bodies, so mods do see
 * them; Lootr answers them by dropping its team cache, which it refills from the server's
 * scoreboard.
 */
final class PrivateScoreboard extends Scoreboard implements ScoreboardMixinSupport.Followed {

    private final MinecraftServer server;
    private final Set<Objective> tracked = Collections.newSetFromMap(new IdentityHashMap<>());

    /** The one bridge object of this scoreboard. */
    private McScoreboard handle;

    PrivateScoreboard(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public Scoreboard serverScoreboard() {
        return server.getScoreboard();
    }

    @Override
    public Scoreboard board() {
        return this;
    }

    McScoreboard handle() {
        return handle;
    }

    void handle(McScoreboard bridgeObject) {
        this.handle = bridgeObject;
    }

    @Override
    public void setDisplayObjective(DisplaySlot slot, Objective objective) {
        Objective old = getDisplayObjective(slot);
        super.setDisplayObjective(slot, objective);
        if (old != objective && old != null) {
            if (slotCount(old) > 0) {
                send(new ClientboundSetDisplayObjectivePacket(slot, objective));
            } else {
                stopTracking(old);
            }
        }
        if (objective != null) {
            if (tracked.contains(objective)) {
                send(new ClientboundSetDisplayObjectivePacket(slot, objective));
            } else {
                send(ScoreboardPackets.start(this, objective));
                tracked.add(objective);
            }
        }
    }

    @Override
    public boolean addPlayerToTeam(String entry, PlayerTeam team) {
        if (!super.addPlayerToTeam(entry, team)) {
            return false;
        }
        send(
                ClientboundSetPlayerTeamPacket.createPlayerPacket(
                        team, entry, ClientboundSetPlayerTeamPacket.Action.ADD));
        return true;
    }

    @Override
    public void removePlayerFromTeam(String entry, PlayerTeam team) {
        super.removePlayerFromTeam(entry, team);
        send(
                ClientboundSetPlayerTeamPacket.createPlayerPacket(
                        team, entry, ClientboundSetPlayerTeamPacket.Action.REMOVE));
    }

    @Override
    public void onObjectiveAdded(Objective objective) {
        if (objective.getCriteria() != ObjectiveCriteria.DUMMY) {
            ScoreboardMixinSupport.follow(this);
        }
    }

    @Override
    public void onObjectiveChanged(Objective objective) {
        if (tracked.contains(objective)) {
            send(
                    new ClientboundSetObjectivePacket(
                            objective, ClientboundSetObjectivePacket.METHOD_CHANGE));
        }
    }

    @Override
    public void onObjectiveRemoved(Objective objective) {
        if (tracked.contains(objective)) {
            stopTracking(objective);
        }
        if (getObjectives().stream()
                .allMatch(other -> other.getCriteria() == ObjectiveCriteria.DUMMY)) {
            ScoreboardMixinSupport.unfollow(this);
        }
    }

    @Override
    protected void onScoreChanged(ScoreHolder holder, Objective objective, Score score) {
        if (tracked.contains(objective)) {
            send(
                    new ClientboundSetScorePacket(
                            holder.getScoreboardName(),
                            objective.getName(),
                            score.value(),
                            Optional.ofNullable(score.display()),
                            Optional.ofNullable(score.numberFormat())));
        }
    }

    @Override
    protected void onScoreLockChanged(ScoreHolder holder, Objective objective) {
        // Nothing to send and nothing to save.
    }

    @Override
    public void onPlayerRemoved(ScoreHolder holder) {
        send(new ClientboundResetScorePacket(holder.getScoreboardName(), null));
    }

    @Override
    public void onPlayerScoreRemoved(ScoreHolder holder, Objective objective) {
        if (tracked.contains(objective)) {
            send(new ClientboundResetScorePacket(holder.getScoreboardName(), objective.getName()));
        }
    }

    @Override
    public void onTeamAdded(PlayerTeam team) {
        send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
    }

    @Override
    public void onTeamChanged(PlayerTeam team) {
        send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, false));
    }

    @Override
    public void onTeamRemoved(PlayerTeam team) {
        send(ClientboundSetPlayerTeamPacket.createRemovePacket(team));
    }

    private void stopTracking(Objective objective) {
        send(ScoreboardPackets.stop(this, objective));
        tracked.remove(objective);
    }

    private int slotCount(Objective objective) {
        int count = 0;
        for (DisplaySlot slot : DisplaySlot.values()) {
            if (getDisplayObjective(slot) == objective) {
                count++;
            }
        }
        return count;
    }

    private void send(Packet<?> packet) {
        send(List.of(packet));
    }

    private void send(List<Packet<?>> packets) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (ScoreboardMixinSupport.shown(player) == this) {
                packets.forEach(player.connection::send);
            }
        }
    }
}
