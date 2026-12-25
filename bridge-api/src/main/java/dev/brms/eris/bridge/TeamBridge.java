// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Collection;
import java.util.Set;

/**
 * One team of a {@link ScoreboardBridge} (ADR-058). Text is a Minecraft JSON component. Only teams
 * of the main scoreboard have game effects (friendly fire, collision, mob targets, death messages);
 * a team of a private one changes what its viewers see, as on Paper.
 *
 * <p>Once the team is no longer {@link #registered} every write throws {@code
 * IllegalStateException("Unregistered scoreboard component")}. Reads keep answering the last state.
 */
public interface TeamBridge {

    /** The game's {@code ChatFormatting} names. Bukkit: OBFUSCATED is {@code MAGIC}. */
    enum Color {
        BLACK,
        DARK_BLUE,
        DARK_GREEN,
        DARK_AQUA,
        DARK_RED,
        DARK_PURPLE,
        GOLD,
        GRAY,
        DARK_GRAY,
        BLUE,
        GREEN,
        AQUA,
        RED,
        LIGHT_PURPLE,
        YELLOW,
        WHITE,
        OBFUSCATED,
        BOLD,
        STRIKETHROUGH,
        UNDERLINE,
        ITALIC,
        /** No colour: the value of a new team. */
        RESET
    }

    /** The game's names, in the order of Bukkit's {@code Team.OptionStatus}. */
    enum Visibility {
        ALWAYS,
        NEVER,
        HIDE_FOR_OTHER_TEAMS,
        HIDE_FOR_OWN_TEAM
    }

    /** The game's names, in the order of Bukkit's {@code Team.OptionStatus}. */
    enum Collision {
        ALWAYS,
        NEVER,
        PUSH_OTHER_TEAMS,
        PUSH_OWN_TEAM
    }

    /** Whether the scoreboard still holds this very team, not a later one of its name. */
    @AnyThread
    boolean registered();

    @AnyThread
    String name();

    @AnyThread
    String displayNameJson();

    @MainThread
    void setDisplayNameJson(String componentJson);

    @AnyThread
    String prefixJson();

    @MainThread
    void setPrefixJson(String componentJson);

    @AnyThread
    String suffixJson();

    @MainThread
    void setSuffixJson(String componentJson);

    @AnyThread
    Color color();

    @MainThread
    void setColor(Color color);

    @AnyThread
    boolean friendlyFire();

    @MainThread
    void setFriendlyFire(boolean allowed);

    @AnyThread
    boolean seesFriendlyInvisibles();

    @MainThread
    void setSeesFriendlyInvisibles(boolean sees);

    @AnyThread
    Visibility nameTagVisibility();

    @MainThread
    void setNameTagVisibility(Visibility visibility);

    @AnyThread
    Visibility deathMessageVisibility();

    @MainThread
    void setDeathMessageVisibility(Visibility visibility);

    @AnyThread
    Collision collision();

    @MainThread
    void setCollision(Collision collision);

    /** The members: player names, entity UUIDs or any text a plugin or command added. */
    @AnyThread
    Set<String> entries();

    /**
     * Adds members. An entry that is in another team of the scoreboard leaves it.
     *
     * @throws IllegalArgumentException when an entry is null; nothing is added then
     */
    @MainThread
    void addEntries(Collection<String> entries);

    /**
     * Removes members; entries that are not in this team are skipped.
     *
     * @return whether any was removed
     */
    @MainThread
    boolean removeEntries(Collection<String> entries);

    /** Removes the team. */
    @MainThread
    void unregister();
}
