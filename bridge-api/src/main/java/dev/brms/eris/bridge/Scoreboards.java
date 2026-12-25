// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/** The server's scoreboard and the private ones plugins make for players (ADR-058). */
public interface Scoreboards {

    /**
     * The scoreboard of the game, which mods and {@code /scoreboard} use too and the world saves;
     * always the same instance. Empty until the game has read it, which is before the overworld's
     * load event: an objective made earlier would make the game discard the saved scoreboard.
     */
    @AnyThread
    Optional<ScoreboardBridge> main();

    /**
     * Makes an empty private scoreboard. Only the players it is shown to see it, it is never saved,
     * and neither mods nor commands see it. The server keeps it while a player looks at it;
     * otherwise it lives as long as the caller holds it or a part of it.
     */
    @MainThread
    ScoreboardBridge create();

    /**
     * The scoreboard a player looks at, {@link #main} unless {@link #show} changed it. The same
     * instance {@link #create} returned. It stays through death and dimension changes and is
     * forgotten after the quit hook, so a player who comes back starts with the main one.
     *
     * @throws IllegalStateException when {@link #main} is empty
     */
    @AnyThread
    ScoreboardBridge shownTo(PlayerBridge player);

    /**
     * Shows a scoreboard to a player in place of the current one: the client forgets the old
     * content and gets the new. Does nothing when the player already looks at it.
     *
     * @return {@code false} when the player has no connection (yet, or any more)
     */
    @MainThread
    boolean show(PlayerBridge player, ScoreboardBridge scoreboard);

    /**
     * The criteria that are not statistics ({@code dummy}, {@code health}, {@code teamkill.red}): a
     * fixed list, which the binding reads once when it starts.
     */
    @MainThread
    List<ScoreCriterion> fixedCriteria();

    /**
     * The criterion the game knows by {@code name}, a statistic of a mod included; empty when there
     * is none or the name is malformed. The first lookup of a statistic registers it with the game,
     * hence the server thread.
     */
    @MainThread
    Optional<ScoreCriterion> criterion(String name);
}
