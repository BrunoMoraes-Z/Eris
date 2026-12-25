// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/** The packets that put a scoreboard on a client and take it off, for both kinds (ADR-058). */
final class ScoreboardPackets {

    private ScoreboardPackets() {}

    /** An objective with its slots and scores, as {@code ServerScoreboard} starts tracking one. */
    static List<Packet<?>> start(Scoreboard board, Objective objective) {
        List<Packet<?>> packets = new ArrayList<>();
        packets.add(
                new ClientboundSetObjectivePacket(
                        objective, ClientboundSetObjectivePacket.METHOD_ADD));
        addSlots(board, objective, packets);
        for (PlayerScoreEntry score : board.listPlayerScores(objective)) {
            packets.add(
                    new ClientboundSetScorePacket(
                            score.owner(),
                            objective.getName(),
                            score.value(),
                            Optional.ofNullable(score.display()),
                            Optional.ofNullable(score.numberFormatOverride())));
        }
        return packets;
    }

    /** The removal of an objective, as {@code ServerScoreboard} stops tracking one. */
    static List<Packet<?>> stop(Scoreboard board, Objective objective) {
        List<Packet<?>> packets = new ArrayList<>();
        packets.add(
                new ClientboundSetObjectivePacket(
                        objective, ClientboundSetObjectivePacket.METHOD_REMOVE));
        addSlots(board, objective, packets);
        return packets;
    }

    /** Every team, then each displayed objective once: the order of a login. */
    static void fill(Scoreboard board, Consumer<Packet<?>> out) {
        for (PlayerTeam team : board.getPlayerTeams()) {
            out.accept(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
        }
        for (Objective objective : displayed(board)) {
            start(board, objective).forEach(out);
        }
    }

    /** What makes a client forget a scoreboard it was filled with. */
    static void clear(Scoreboard board, Consumer<Packet<?>> out) {
        for (Objective objective : displayed(board)) {
            out.accept(
                    new ClientboundSetObjectivePacket(
                            objective, ClientboundSetObjectivePacket.METHOD_REMOVE));
        }
        for (PlayerTeam team : board.getPlayerTeams()) {
            out.accept(ClientboundSetPlayerTeamPacket.createRemovePacket(team));
        }
    }

    private static List<Objective> displayed(Scoreboard board) {
        Set<Objective> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Objective> objectives = new ArrayList<>();
        for (DisplaySlot slot : DisplaySlot.values()) {
            Objective objective = board.getDisplayObjective(slot);
            if (objective != null && seen.add(objective)) {
                objectives.add(objective);
            }
        }
        return objectives;
    }

    private static void addSlots(Scoreboard board, Objective objective, List<Packet<?>> packets) {
        for (DisplaySlot slot : DisplaySlot.values()) {
            if (board.getDisplayObjective(slot) == objective) {
                packets.add(new ClientboundSetDisplayObjectivePacket(slot, objective));
            }
        }
    }
}
