// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ScoreCriterion;
import dev.brms.eris.bridge.ScoreboardBridge;
import dev.brms.eris.bridge.Scoreboards;
import dev.brms.eris.mc1211.platform.ScoreboardMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/** The game's scoreboard and the private ones of plugins (ADR-058). Installs no listener. */
final class McScoreboards implements Scoreboards {

    private final ErisGameBridge bridge;
    private final BooleanSupplier overworldLoaded;
    private final McScoreboard main;
    private volatile boolean read;

    /**
     * @param overworldLoaded whether the overworld's load event was seen; the game reads the saved
     *     scoreboard just before it
     */
    McScoreboards(ErisGameBridge bridge, BooleanSupplier overworldLoaded) {
        this.bridge = bridge;
        this.overworldLoaded = overworldLoaded;
        this.main = new McScoreboard(bridge, bridge.server().getScoreboard());
    }

    @Override
    public Optional<ScoreboardBridge> main() {
        // Latched: the overworld unloads at the end of a stop, the scoreboard stays usable.
        if (!read && overworldLoaded.getAsBoolean()) {
            read = true;
        }
        return read ? Optional.of(main) : Optional.empty();
    }

    @Override
    public ScoreboardBridge create() {
        bridge.requireMainThread("scoreboard creation");
        PrivateScoreboard board = new PrivateScoreboard(bridge.server());
        McScoreboard handle = new McScoreboard(bridge, board);
        board.handle(handle);
        return handle;
    }

    @Override
    public ScoreboardBridge shownTo(PlayerBridge player) {
        if (main().isEmpty()) {
            throw new IllegalStateException("The scoreboard is not loaded yet");
        }
        ServerPlayer current = online(player);
        if (current != null
                && ScoreboardMixinSupport.shown(current) instanceof PrivateScoreboard board) {
            return board.handle();
        }
        return main;
    }

    @Override
    public boolean show(PlayerBridge player, ScoreboardBridge scoreboard) {
        bridge.requireMainThread("scoreboard change");
        if (!(scoreboard instanceof McScoreboard target)) {
            throw new IllegalArgumentException("Not a scoreboard of this server");
        }
        ServerPlayer current = online(player);
        if (current == null || current.connection == null) {
            return false;
        }
        Scoreboard shown = ScoreboardMixinSupport.shown(current);
        Scoreboard old = shown != null ? shown : main.board();
        if (old == target.board()) {
            return true;
        }
        ScoreboardMixinSupport.show(current, target == main ? null : target.board());
        ScoreboardPackets.clear(old, current.connection::send);
        ScoreboardPackets.fill(target.board(), current.connection::send);
        return true;
    }

    @Override
    public List<ScoreCriterion> fixedCriteria() {
        bridge.requireMainThread("scoreboard criteria");
        List<ScoreCriterion> criteria = new ArrayList<>();
        for (String name : ObjectiveCriteria.getCustomCriteriaNames()) {
            ObjectiveCriteria.byName(name).ifPresent(found -> criteria.add(describe(found)));
        }
        return List.copyOf(criteria);
    }

    @Override
    public Optional<ScoreCriterion> criterion(String name) {
        bridge.requireMainThread("scoreboard criterion lookup");
        return find(name).map(McScoreboards::describe);
    }

    /** The game's criterion of a name; empty when there is none or the name is malformed. */
    static Optional<ObjectiveCriteria> find(String name) {
        try {
            return ObjectiveCriteria.byName(name);
        } catch (net.minecraft.ResourceLocationException malformed) {
            return Optional.empty();
        }
    }

    static ScoreCriterion describe(ObjectiveCriteria criteria) {
        return new ScoreCriterion(
                criteria.getName(),
                criteria.isReadOnly(),
                ScoreCriterion.Render.valueOf(criteria.getDefaultRenderType().name()));
    }

    private ServerPlayer online(PlayerBridge player) {
        // By UUID a machine would be its owner (ADR-040).
        if (player.machine().isPresent()) {
            return null;
        }
        return McBossBars.read(
                () -> bridge.server().getPlayerList().getPlayer(player.uuid()), null);
    }
}
