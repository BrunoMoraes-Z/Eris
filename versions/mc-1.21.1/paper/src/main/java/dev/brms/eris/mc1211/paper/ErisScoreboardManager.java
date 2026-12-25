// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;

/**
 * The manager that plugins (and ACF inside Multiverse-Core) store while they start (ADR-058). The
 * scoreboards themselves are not implemented yet: both methods throw.
 */
final class ErisScoreboardManager implements ScoreboardManager {

    private final ErisServer server;

    ErisScoreboardManager(ErisServer server) {
        this.server = server;
    }

    @Override
    public Scoreboard getMainScoreboard() {
        server.bridge().scoreboards();
        throw Unsupported.method("ScoreboardManager#getMainScoreboard");
    }

    @Override
    public Scoreboard getNewScoreboard() {
        server.bridge().scoreboards();
        throw Unsupported.method("ScoreboardManager#getNewScoreboard");
    }
}
