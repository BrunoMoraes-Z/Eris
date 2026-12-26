// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ObjectiveBridge;
import dev.brms.eris.bridge.ScoreCriterion;
import dev.brms.eris.bridge.ScoreboardBridge;
import dev.brms.eris.bridge.TeamBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/**
 * One {@link Scoreboard} of the game, the server's or a {@link PrivateScoreboard}: every call is
 * the game's own, so on the server's one mods, {@code /scoreboard}, the save file and the clients
 * see each change.
 */
final class McScoreboard implements ScoreboardBridge {

    private final ErisGameBridge bridge;
    private final Scoreboard board;

    McScoreboard(ErisGameBridge bridge, Scoreboard board) {
        this.bridge = bridge;
        this.board = board;
    }

    Scoreboard board() {
        return board;
    }

    @Override
    public boolean isMain() {
        return board == bridge.server().getScoreboard();
    }

    @Override
    public List<ObjectiveBridge> objectives() {
        List<Objective> all =
                McBossBars.read(() -> McBossBars.copy(board.getObjectives()), List.of());
        List<ObjectiveBridge> objectives = new ArrayList<>(all.size());
        for (Objective objective : all) {
            objectives.add(wrap(objective));
        }
        return List.copyOf(objectives);
    }

    @Override
    public Optional<ObjectiveBridge> objective(String name) {
        Objective found = McBossBars.read(() -> board.getObjective(name), null);
        return Optional.ofNullable(found).map(this::wrap);
    }

    @Override
    public ObjectiveBridge createObjective(
            String name, String criterion, String displayNameJson, ScoreCriterion.Render render) {
        bridge.requireMainThread("scoreboard objective creation");
        if (board.getObjective(name) != null) {
            throw new IllegalArgumentException(
                    "An objective of name '" + name + "' already exists");
        }
        return wrap(
                board.addObjective(
                        name,
                        McScoreboards.find(criterion).orElse(ObjectiveCriteria.DUMMY),
                        component(displayNameJson),
                        ObjectiveCriteria.RenderType.valueOf(render.name()),
                        true,
                        null));
    }

    @Override
    public Optional<ObjectiveBridge> displayed(Slot slot) {
        Objective found = McBossBars.read(() -> board.getDisplayObjective(slot(slot)), null);
        return Optional.ofNullable(found).map(this::wrap);
    }

    @Override
    public void display(Slot slot, Optional<ObjectiveBridge> objective) {
        bridge.requireMainThread("scoreboard display");
        Objective target = null;
        if (objective.isPresent()) {
            if (!(objective.get() instanceof McObjective mine) || mine.board() != board) {
                throw new IllegalArgumentException("The objective is of another scoreboard");
            }
            target = mine.live();
        }
        board.setDisplayObjective(slot(slot), target);
    }

    @Override
    public Set<String> entries() {
        return McBossBars.read(
                () ->
                        board.getTrackedPlayers().stream()
                                // The game keeps an entry whose last objective was removed.
                                .filter(holder -> !board.listPlayerScores(holder).isEmpty())
                                .map(ScoreHolder::getScoreboardName)
                                .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                Set.of());
    }

    @Override
    public void resetScores(String entry) {
        bridge.requireMainThread("scoreboard reset");
        board.resetAllPlayerScores(ScoreHolder.forNameOnly(entry));
    }

    @Override
    public List<TeamBridge> teams() {
        List<PlayerTeam> all =
                McBossBars.read(() -> McBossBars.copy(board.getPlayerTeams()), List.of());
        List<TeamBridge> teams = new ArrayList<>(all.size());
        for (PlayerTeam team : all) {
            teams.add(wrap(team));
        }
        return List.copyOf(teams);
    }

    @Override
    public Optional<TeamBridge> team(String name) {
        PlayerTeam found = McBossBars.read(() -> board.getPlayerTeam(name), null);
        return Optional.ofNullable(found).map(this::wrap);
    }

    @Override
    public Optional<TeamBridge> teamOf(String entry) {
        PlayerTeam found = McBossBars.read(() -> board.getPlayersTeam(entry), null);
        return Optional.ofNullable(found).map(this::wrap);
    }

    @Override
    public TeamBridge createTeam(String name) {
        bridge.requireMainThread("scoreboard team creation");
        // The game would answer the existing team.
        if (board.getPlayerTeam(name) != null) {
            throw new IllegalArgumentException("Team name '" + name + "' is already in use");
        }
        return wrap(board.addPlayerTeam(name));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof McScoreboard scoreboard && scoreboard.board == board;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(board);
    }

    Component component(String json) {
        return Texts.json(json, bridge.server().registryAccess());
    }

    String json(Component component) {
        return Texts.toJson(component, bridge.server().registryAccess());
    }

    ErisGameBridge bridge() {
        return bridge;
    }

    private McObjective wrap(Objective objective) {
        return new McObjective(this, objective);
    }

    private McTeam wrap(PlayerTeam team) {
        return new McTeam(this, team);
    }

    /** The bridge lists the slots in the game's order. */
    static DisplaySlot slot(Slot slot) {
        return DisplaySlot.BY_ID.apply(slot.ordinal());
    }
}
