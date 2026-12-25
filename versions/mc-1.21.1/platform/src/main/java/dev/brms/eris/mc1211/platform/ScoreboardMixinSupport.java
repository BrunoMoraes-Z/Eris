// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/**
 * The state behind the two scoreboard Mixins (ADR-058): which players look at a private scoreboard,
 * and which private scoreboards follow a criterion. Both are empty without plugins, and each hook
 * reads one static flag then.
 */
public final class ScoreboardMixinSupport {

    /** A private scoreboard, which knows the server it belongs to. */
    public interface Followed {

        /** The scoreboard of that server, whose criteria updates the private one follows. */
        Scoreboard serverScoreboard();

        Scoreboard board();
    }

    /** The private scoreboard a player was shown, and the session it was shown in. */
    private record View(ServerGamePacketListenerImpl connection, Scoreboard board) {}

    private static final Map<UUID, View> VIEWS = new ConcurrentHashMap<>();
    // Weak: an objective a plugin keeps holds its scoreboard, and nothing else does.
    private static final Set<Followed> COUNTING = Collections.newSetFromMap(new WeakHashMap<>());

    private static volatile boolean viewing;
    private static volatile boolean counting;
    private static boolean failureLogged;

    private ScoreboardMixinSupport() {}

    /** Forgets everything, when the bridge closes. */
    public static void reset() {
        VIEWS.clear();
        viewing = false;
        synchronized (COUNTING) {
            COUNTING.clear();
            counting = false;
        }
    }

    /** Whether any player looks at a private scoreboard. */
    public static boolean viewing() {
        return viewing;
    }

    /** Whether any private scoreboard may have a criterion the game updates. */
    public static boolean counting() {
        return counting;
    }

    /**
     * The private scoreboard this session of the player looks at, {@code null} for the main one.
     */
    public static Scoreboard shown(ServerPlayer player) {
        View view = VIEWS.get(player.getUUID());
        return view != null && view.connection() == player.connection ? view.board() : null;
    }

    /** Remembers what a player looks at; {@code null} is the main scoreboard. */
    public static void show(ServerPlayer player, Scoreboard privateBoard) {
        if (privateBoard == null) {
            VIEWS.remove(player.getUUID());
        } else {
            VIEWS.put(player.getUUID(), new View(player.connection, privateBoard));
        }
        viewing = !VIEWS.isEmpty();
    }

    /** Drops the state of a session that ended. */
    public static void forget(ServerPlayer player) {
        VIEWS.computeIfPresent(
                player.getUUID(),
                (id, view) -> view.connection() == player.connection ? null : view);
        viewing = !VIEWS.isEmpty();
    }

    /**
     * A broadcast of the server's scoreboard while somebody looks elsewhere: sends the packet to
     * everybody else. A {@code ServerScoreboard} a mod made for itself is not the server's.
     *
     * @return whether the game's own broadcast is still to run
     */
    public static boolean broadcast(Scoreboard source, PlayerList players, Packet<?> packet) {
        if (source != players.getServer().getScoreboard()) {
            return true;
        }
        for (ServerPlayer player : players.getPlayers()) {
            if (shown(player) == null) {
                player.connection.send(packet);
            }
        }
        return false;
    }

    /** Whether a scoreboard may send to this connection: not the server's to a private viewer. */
    public static boolean sends(Scoreboard source, ServerGamePacketListenerImpl connection) {
        ServerPlayer player = connection.player;
        return shown(player) == null || source != player.server.getScoreboard();
    }

    /** A private scoreboard got an objective with a criterion other than {@code dummy}. */
    public static void follow(Followed privateBoard) {
        synchronized (COUNTING) {
            COUNTING.add(privateBoard);
            counting = true;
        }
    }

    /** A private scoreboard lost its last such objective. */
    public static void unfollow(Followed privateBoard) {
        synchronized (COUNTING) {
            COUNTING.remove(privateBoard);
            counting = !COUNTING.isEmpty();
        }
    }

    /** Runs the game's criterion update of its own scoreboard on the private ones too. */
    public static void update(
            Scoreboard source,
            ObjectiveCriteria criteria,
            ScoreHolder holder,
            Consumer<ScoreAccess> action) {
        // The update of a private board below comes through the same hook: without this, one game
        // update would walk every board once per board.
        if (source instanceof Followed) {
            return;
        }
        Followed[] boards;
        synchronized (COUNTING) {
            boards = COUNTING.toArray(new Followed[0]);
            counting = boards.length > 0;
        }
        for (Followed followed : boards) {
            if (followed.serverScoreboard() != source) {
                continue;
            }
            try {
                followed.board().forAllObjectives(criteria, holder, action);
            } catch (RuntimeException failure) {
                // A private scoreboard is plugin state: it must not break the game's own update.
                if (!failureLogged) {
                    failureLogged = true;
                    org.slf4j.LoggerFactory.getLogger(ScoreboardMixinSupport.class)
                            .warn("Could not update a plugin's scoreboard (logged once)", failure);
                }
            }
        }
    }
}
