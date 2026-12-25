// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.collect.MapMaker;
import dev.brms.eris.bridge.ScoreboardBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedScoreboardManager;
import java.util.concurrent.ConcurrentMap;

/**
 * Paper's {@code CraftScoreboardManager} over the bridge (ADR-058). There is one {@link
 * ErisScoreboard} per bridge scoreboard, because plugins compare scoreboards with {@code ==}. Which
 * player looks at which is the platform's state, not kept here.
 */
final class ErisScoreboardManager extends UnsupportedScoreboardManager {

    private final ErisServer server;

    /** Weak on both sides, keys compared by identity: a bridge scoreboard is one object. */
    private final ConcurrentMap<ScoreboardBridge, ErisScoreboard> boards =
            new MapMaker().weakKeys().weakValues().makeMap();

    /** Held so that the main scoreboard stays the same object. */
    private volatile ErisScoreboard main;

    ErisScoreboardManager(ErisServer server) {
        this.server = server;
    }

    ErisScoreboard wrap(ScoreboardBridge board) {
        return boards.computeIfAbsent(board, key -> new ErisScoreboard(server, key));
    }

    @Override
    public ErisScoreboard getMainScoreboard() {
        ErisScoreboard found = main;
        if (found == null) {
            found =
                    wrap(
                            server.bridge()
                                    .scoreboards()
                                    .main()
                                    .orElseThrow(() ->
                                            new IllegalStateException(
                                                    "The scoreboard is not loaded yet")));
            main = found;
        }
        return found;
    }

    @Override
    public ErisScoreboard getNewScoreboard() {
        AsyncGuard.catchOp(server, "scoreboard creation");
        return wrap(server.bridge().scoreboards().create());
    }
}
