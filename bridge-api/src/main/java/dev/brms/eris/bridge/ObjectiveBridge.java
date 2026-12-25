// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * One objective of a {@link ScoreboardBridge} and its scores (ADR-058). Text is a Minecraft JSON
 * component.
 *
 * <p>Once the objective is no longer {@link #registered} every write throws {@code
 * IllegalStateException("Unregistered scoreboard component")}, so nothing is written to an
 * objective the game has dropped. Reads keep answering the last state.
 */
public interface ObjectiveBridge {

    /** Whether the scoreboard still holds this very objective, not a later one of its name. */
    @AnyThread
    boolean registered();

    @AnyThread
    String name();

    @AnyThread
    ScoreCriterion criterion();

    @AnyThread
    String displayNameJson();

    @MainThread
    void setDisplayNameJson(String componentJson);

    @AnyThread
    ScoreCriterion.Render render();

    @MainThread
    void setRender(ScoreCriterion.Render render);

    /** Whether writing a score also sets its display name to the owner's. */
    @AnyThread
    boolean autoUpdateDisplay();

    @MainThread
    void setAutoUpdateDisplay(boolean autoUpdate);

    /** The number format; empty for the game's default and for a type only a mod knows. */
    @AnyThread
    Optional<ScoreNumberFormat> numberFormat();

    /** Sets the number format, or goes back to the default. */
    @MainThread
    void setNumberFormat(Optional<ScoreNumberFormat> format);

    /** Removes the objective with its scores and from every slot. */
    @MainThread
    void unregister();

    /** The score of an entry; empty when it has none. Never creates one. */
    @AnyThread
    Optional<ScoreState> score(String entry);

    /**
     * Sets a score, creating it if needed.
     *
     * @throws IllegalStateException when the criterion is read-only
     */
    @MainThread
    void setScore(ScoreOwner owner, int value);

    /** Sets or clears the display name of a score, creating the score (0) if needed. */
    @MainThread
    void setScoreDisplay(ScoreOwner owner, Optional<String> componentJson);

    /** Sets or clears the number format of a score, creating the score (0) if needed. */
    @MainThread
    void setScoreFormat(ScoreOwner owner, Optional<ScoreNumberFormat> format);

    /** Locks or unlocks a score for {@code /trigger}, creating the score (0) if needed. */
    @MainThread
    void setScoreLocked(ScoreOwner owner, boolean locked);

    /** Removes the score of an entry. */
    @MainThread
    void resetScore(String entry);
}
