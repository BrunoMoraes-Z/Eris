// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.common.collect.ImmutableSet;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ObjectiveBridge;
import dev.brms.eris.bridge.ScoreCriterion;
import dev.brms.eris.bridge.ScoreboardBridge;
import dev.brms.eris.bridge.TeamBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedScoreboard;
import java.util.Optional;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Entity;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.RenderType;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Team;

/**
 * A Bukkit scoreboard over a bridge scoreboard (ADR-058), with the checks, their order and their
 * messages of Paper's {@code CraftScoreboard} (1.21.1 build 133).
 */
@SuppressWarnings("deprecation") // the old calls plugins still make
final class ErisScoreboard extends UnsupportedScoreboard {

    private static final int MAX_NAME = 32767;

    private final ErisServer server;
    private final ScoreboardBridge board;

    ErisScoreboard(ErisServer server, ScoreboardBridge board) {
        this.server = server;
        this.board = board;
    }

    ScoreboardBridge handle() {
        return board;
    }

    ErisServer server() {
        return server;
    }

    private ErisObjective wrap(ObjectiveBridge objective) {
        return new ErisObjective(this, objective);
    }

    private ErisTeam wrap(TeamBridge team) {
        return new ErisTeam(this, team);
    }

    // ---- Objectives -----------------------------------------------------------------------

    @Override
    public Objective registerNewObjective(String name, String criteria) {
        return registerNewObjective(name, criteria, name);
    }

    @Override
    public Objective registerNewObjective(String name, String criteria, Component displayName) {
        return registerNewObjective(name, criteria, displayName, RenderType.INTEGER);
    }

    @Override
    public Objective registerNewObjective(
            String name, String criteria, Component displayName, RenderType renderType) {
        return registerNewObjective(
                name, server.getScoreboardCriteria(criteria), displayName, renderType);
    }

    @Override
    public Objective registerNewObjective(String name, String criteria, String displayName) {
        return registerNewObjective(name, criteria, displayName, RenderType.INTEGER);
    }

    @Override
    public Objective registerNewObjective(
            String name, String criteria, String displayName, RenderType renderType) {
        return registerNewObjective(
                name, server.getScoreboardCriteria(criteria), displayName, renderType);
    }

    @Override
    public Objective registerNewObjective(String name, Criteria criteria, String displayName) {
        return registerNewObjective(name, criteria, displayName, RenderType.INTEGER);
    }

    @Override
    public Objective registerNewObjective(
            String name, Criteria criteria, String displayName, RenderType renderType) {
        return registerNewObjective(name, criteria, ErisText.fromLegacy(displayName), renderType);
    }

    @Override
    public Objective registerNewObjective(String name, Criteria criteria, Component displayName) {
        return registerNewObjective(name, criteria, displayName, RenderType.INTEGER);
    }

    @Override
    public Objective registerNewObjective(
            String name, Criteria criteria, Component displayName, RenderType renderType) {
        checkArgument(name != null, "Objective name cannot be null");
        checkArgument(criteria != null, "Criteria cannot be null");
        checkArgument(renderType != null, "RenderType cannot be null");
        checkArgument(
                name.length() <= MAX_NAME,
                "The name '%s' is longer than the limit of 32767 characters (%s)",
                name,
                name.length());
        String json = ScoreboardSupport.json(displayName);
        String criterion = criteria.getName();
        ScoreCriterion.Render render = ScoreCriterion.Render.valueOf(renderType.name());
        return ScoreboardSupport.answering(
                server,
                "scoreboard objective creation",
                () -> {
                    checkArgument(
                            board.objective(name).isEmpty(),
                            "An objective of name '%s' already exists",
                            name);
                    return wrap(board.createObjective(name, criterion, json, render));
                });
    }

    @Override
    public Objective getObjective(String name) {
        checkArgument(name != null, "Objective name cannot be null");
        return board.objective(name).map(this::wrap).orElse(null);
    }

    @Override
    public Objective getObjective(DisplaySlot slot) {
        checkArgument(slot != null, "Display slot cannot be null");
        return board.displayed(ErisObjective.slot(slot)).map(this::wrap).orElse(null);
    }

    @Override
    public Set<Objective> getObjectives() {
        ImmutableSet.Builder<Objective> all = ImmutableSet.builder();
        board.objectives().forEach(objective -> all.add(wrap(objective)));
        return all.build();
    }

    @Override
    public Set<Objective> getObjectivesByCriteria(String criteria) {
        checkArgument(criteria != null, "Criteria name cannot be null");
        ImmutableSet.Builder<Objective> found = ImmutableSet.builder();
        board.objectives().stream()
                .filter(objective -> objective.criterion().name().equals(criteria))
                .forEach(objective -> found.add(wrap(objective)));
        return found.build();
    }

    @Override
    public Set<Objective> getObjectivesByCriteria(Criteria criteria) {
        checkArgument(criteria != null, "Criteria cannot be null");
        return getObjectivesByCriteria(criteria.getName());
    }

    @Override
    public void clearSlot(DisplaySlot slot) {
        checkArgument(slot != null, "Slot cannot be null");
        ScoreboardBridge.Slot target = ErisObjective.slot(slot);
        AsyncGuard.run(
                server, "Scoreboard#clearSlot", () -> board.display(target, Optional.empty()));
    }

    // ---- Scores ---------------------------------------------------------------------------

    private Set<Score> scores(String entry, Optional<EntityBridge> entity) {
        checkArgument(entry != null, "Entry cannot be null");
        ImmutableSet.Builder<Score> scores = ImmutableSet.builder();
        board.objectives()
                .forEach(objective -> scores.add(new ErisScore(wrap(objective), entry, entity)));
        return scores.build();
    }

    @Override
    public Set<Score> getScores(String entry) {
        return scores(entry, Optional.empty());
    }

    @Override
    public Set<Score> getScores(OfflinePlayer player) {
        checkArgument(player != null, "OfflinePlayer cannot be null");
        return scores(ScoreboardSupport.entry(player), ScoreboardSupport.entity(server, player));
    }

    @Override
    public Set<Score> getScoresFor(Entity entity) {
        checkArgument(entity != null, "Entity cannot be null");
        return scores(ScoreboardSupport.entry(entity), ScoreboardSupport.entity(server, entity));
    }

    @Override
    public void resetScores(String entry) {
        checkArgument(entry != null, "Entry cannot be null");
        AsyncGuard.run(server, "Scoreboard#resetScores", () -> board.resetScores(entry));
    }

    @Override
    public void resetScores(OfflinePlayer player) {
        checkArgument(player != null, "OfflinePlayer cannot be null");
        resetScores(ScoreboardSupport.entry(player));
    }

    @Override
    public void resetScoresFor(Entity entity) {
        checkArgument(entity != null, "Entity cannot be null");
        resetScores(ScoreboardSupport.entry(entity));
    }

    @Override
    public Set<String> getEntries() {
        return ImmutableSet.copyOf(board.entries());
    }

    @Override
    public Set<OfflinePlayer> getPlayers() {
        ImmutableSet.Builder<OfflinePlayer> players = ImmutableSet.builder();
        board.entries().forEach(entry -> players.add(server.getOfflinePlayer(entry)));
        return players.build();
    }

    // ---- Teams ----------------------------------------------------------------------------

    @Override
    public Team registerNewTeam(String name) {
        checkArgument(name != null, "Team name cannot be null");
        checkArgument(
                name.length() <= MAX_NAME,
                "Team name '%s' is longer than the limit of 32767 characters (%s)",
                name,
                name.length());
        return ScoreboardSupport.answering(
                server,
                "scoreboard team creation",
                () -> {
                    checkArgument(
                            board.team(name).isEmpty(), "Team name '%s' is already in use", name);
                    return wrap(board.createTeam(name));
                });
    }

    @Override
    public Team getTeam(String name) {
        checkArgument(name != null, "Team name cannot be null");
        return board.team(name).map(this::wrap).orElse(null);
    }

    @Override
    public Set<Team> getTeams() {
        ImmutableSet.Builder<Team> teams = ImmutableSet.builder();
        board.teams().forEach(team -> teams.add(wrap(team)));
        return teams.build();
    }

    @Override
    public Team getPlayerTeam(OfflinePlayer player) {
        checkArgument(player != null, "OfflinePlayer cannot be null");
        return board.teamOf(ScoreboardSupport.entry(player)).map(this::wrap).orElse(null);
    }

    @Override
    public Team getEntryTeam(String entry) {
        checkArgument(entry != null, "Entry cannot be null");
        return board.teamOf(entry).map(this::wrap).orElse(null);
    }

    @Override
    public Team getEntityTeam(Entity entity) {
        checkArgument(entity != null, "Entity cannot be null");
        return getEntryTeam(ScoreboardSupport.entry(entity));
    }
}
