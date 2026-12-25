// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * One scoreboard (ADR-058): the game's, or a private one of a plugin. Reads answer the live state,
 * whoever changed it; collections are immutable copies. Off the server thread a read is a racy
 * snapshot that never throws, and a write throws {@code IllegalStateException}.
 *
 * <p>Two instances are equal when they stand for the same scoreboard of the game; the same holds
 * for objectives and teams.
 */
public interface ScoreboardBridge {

    /** The names of Bukkit's {@code DisplaySlot}, in the game's order. */
    enum Slot {
        PLAYER_LIST,
        SIDEBAR,
        BELOW_NAME,
        SIDEBAR_TEAM_BLACK,
        SIDEBAR_TEAM_DARK_BLUE,
        SIDEBAR_TEAM_DARK_GREEN,
        SIDEBAR_TEAM_DARK_AQUA,
        SIDEBAR_TEAM_DARK_RED,
        SIDEBAR_TEAM_DARK_PURPLE,
        SIDEBAR_TEAM_GOLD,
        SIDEBAR_TEAM_GRAY,
        SIDEBAR_TEAM_DARK_GRAY,
        SIDEBAR_TEAM_BLUE,
        SIDEBAR_TEAM_GREEN,
        SIDEBAR_TEAM_AQUA,
        SIDEBAR_TEAM_RED,
        SIDEBAR_TEAM_LIGHT_PURPLE,
        SIDEBAR_TEAM_YELLOW,
        SIDEBAR_TEAM_WHITE
    }

    /** Whether this is the scoreboard of the game, {@link Scoreboards#main}. */
    @AnyThread
    boolean isMain();

    @AnyThread
    List<ObjectiveBridge> objectives();

    @AnyThread
    Optional<ObjectiveBridge> objective(String name);

    /**
     * Makes an objective without a display slot. The display name of its scores follows the owner
     * ({@link ObjectiveBridge#autoUpdateDisplay}) and it has no number format, as on Paper.
     *
     * @param criterion a name {@link Scoreboards#criterion} knows; any other counts as {@code
     *     dummy}, as on Paper
     * @throws IllegalArgumentException when the name is taken
     */
    @MainThread
    ObjectiveBridge createObjective(
            String name, String criterion, String displayNameJson, ScoreCriterion.Render render);

    /** The objective shown in a slot. */
    @AnyThread
    Optional<ObjectiveBridge> displayed(Slot slot);

    /**
     * Shows an objective in a slot, or empties the slot. Other slots of the objective stay.
     *
     * @throws IllegalArgumentException when the objective is of another scoreboard
     * @throws IllegalStateException when the objective is no longer registered
     */
    @MainThread
    void display(Slot slot, Optional<ObjectiveBridge> objective);

    /** Every entry that has a score. An entry that is only in a team is not listed. */
    @AnyThread
    Set<String> entries();

    /** Removes the scores of an entry in every objective. */
    @MainThread
    void resetScores(String entry);

    @AnyThread
    List<TeamBridge> teams();

    @AnyThread
    Optional<TeamBridge> team(String name);

    /** The team an entry is in. */
    @AnyThread
    Optional<TeamBridge> teamOf(String entry);

    /**
     * Makes an empty team.
     *
     * @throws IllegalArgumentException when the name is taken
     */
    @MainThread
    TeamBridge createTeam(String name);
}
