// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.common.collect.ImmutableSet;
import dev.brms.eris.bridge.TeamBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedTeam;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.NameTagVisibility;
import org.bukkit.scoreboard.Scoreboard;

/**
 * Paper's {@code CraftTeam}: every call but {@link #getScoreboard} needs a registered team. As with
 * objectives, a handle of a removed team stays dead when the name is used again (ADR-058).
 */
@SuppressWarnings("deprecation") // the old calls plugins still make
final class ErisTeam extends UnsupportedTeam {

    private final ErisScoreboard scoreboard;
    private final TeamBridge team;

    ErisTeam(ErisScoreboard scoreboard, TeamBridge team) {
        this.scoreboard = scoreboard;
        this.team = team;
    }

    private TeamBridge live() {
        if (!team.registered()) {
            throw new IllegalStateException(ScoreboardSupport.UNREGISTERED);
        }
        return team;
    }

    private void write(String method, Runnable action) {
        live();
        ScoreboardSupport.write(scoreboard.server(), method, team::registered, action);
    }

    @Override
    public String getName() {
        return live().name();
    }

    @Override
    public Scoreboard getScoreboard() {
        return scoreboard;
    }

    // ---- Text -----------------------------------------------------------------------------

    @Override
    public Component displayName() {
        return ScoreboardSupport.component(live().displayNameJson());
    }

    @Override
    public void displayName(Component displayName) {
        String json = ScoreboardSupport.json(displayName);
        write("Team#displayName", () -> team.setDisplayNameJson(json));
    }

    @Override
    public Component prefix() {
        return ScoreboardSupport.component(live().prefixJson());
    }

    @Override
    public void prefix(Component prefix) {
        String json = ScoreboardSupport.json(prefix);
        write("Team#prefix", () -> team.setPrefixJson(json));
    }

    @Override
    public Component suffix() {
        return ScoreboardSupport.component(live().suffixJson());
    }

    @Override
    public void suffix(Component suffix) {
        String json = ScoreboardSupport.json(suffix);
        write("Team#suffix", () -> team.setSuffixJson(json));
    }

    @Override
    public String getDisplayName() {
        return ScoreboardSupport.legacy(live().displayNameJson());
    }

    @Override
    public void setDisplayName(String displayName) {
        checkArgument(displayName != null, "Display name cannot be null");
        String json = ScoreboardSupport.fromLegacy(displayName);
        write("Team#setDisplayName", () -> team.setDisplayNameJson(json));
    }

    @Override
    public String getPrefix() {
        return ScoreboardSupport.legacy(live().prefixJson());
    }

    @Override
    public void setPrefix(String prefix) {
        checkArgument(prefix != null, "Prefix cannot be null");
        String json = ScoreboardSupport.fromLegacy(prefix);
        write("Team#setPrefix", () -> team.setPrefixJson(json));
    }

    @Override
    public String getSuffix() {
        return ScoreboardSupport.legacy(live().suffixJson());
    }

    @Override
    public void setSuffix(String suffix) {
        checkArgument(suffix != null, "Suffix cannot be null");
        String json = ScoreboardSupport.fromLegacy(suffix);
        write("Team#setSuffix", () -> team.setSuffixJson(json));
    }

    // ---- Colour ---------------------------------------------------------------------------

    /** The adventure colour; null for reset and for the formatting codes. */
    private NamedTextColor named() {
        return NamedTextColor.NAMES.value(live().color().name().toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean hasColor() {
        return named() != null;
    }

    @Override
    public TextColor color() {
        NamedTextColor color = named();
        if (color == null) {
            throw new IllegalStateException("Team colors must have hex values");
        }
        return color;
    }

    @Override
    public void color(NamedTextColor color) {
        TeamBridge.Color value =
                color == null
                        ? TeamBridge.Color.RESET
                        : TeamBridge.Color.valueOf(
                                NamedTextColor.NAMES.key(color).toUpperCase(Locale.ROOT));
        write("Team#color", () -> team.setColor(value));
    }

    @Override
    public ChatColor getColor() {
        TeamBridge.Color color = live().color();
        return color == TeamBridge.Color.OBFUSCATED
                ? ChatColor.MAGIC
                : ChatColor.valueOf(color.name());
    }

    @Override
    public void setColor(ChatColor color) {
        checkArgument(color != null, "Color cannot be null");
        TeamBridge.Color value =
                color == ChatColor.MAGIC
                        ? TeamBridge.Color.OBFUSCATED
                        : TeamBridge.Color.valueOf(color.name());
        write("Team#setColor", () -> team.setColor(value));
    }

    // ---- Rules ----------------------------------------------------------------------------

    @Override
    public boolean allowFriendlyFire() {
        return live().friendlyFire();
    }

    @Override
    public void setAllowFriendlyFire(boolean enabled) {
        write("Team#setAllowFriendlyFire", () -> team.setFriendlyFire(enabled));
    }

    @Override
    public boolean canSeeFriendlyInvisibles() {
        return live().seesFriendlyInvisibles();
    }

    @Override
    public void setCanSeeFriendlyInvisibles(boolean enabled) {
        write("Team#setCanSeeFriendlyInvisibles", () -> team.setSeesFriendlyInvisibles(enabled));
    }

    @Override
    public NameTagVisibility getNameTagVisibility() {
        return NameTagVisibility.valueOf(live().nameTagVisibility().name());
    }

    @Override
    public void setNameTagVisibility(NameTagVisibility visibility) {
        TeamBridge.Visibility value = TeamBridge.Visibility.valueOf(visibility.name());
        write("Team#setNameTagVisibility", () -> team.setNameTagVisibility(value));
    }

    @Override
    public OptionStatus getOption(Option option) {
        TeamBridge live = live();
        int ordinal =
                switch (option) {
                    case NAME_TAG_VISIBILITY -> live.nameTagVisibility().ordinal();
                    case DEATH_MESSAGE_VISIBILITY -> live.deathMessageVisibility().ordinal();
                    case COLLISION_RULE -> live.collision().ordinal();
                };
        return OptionStatus.values()[ordinal];
    }

    @Override
    public void setOption(Option option, OptionStatus status) {
        live();
        int ordinal = status.ordinal();
        Runnable change =
                switch (option) {
                    case NAME_TAG_VISIBILITY ->
                            () ->
                                    team.setNameTagVisibility(
                                            TeamBridge.Visibility.values()[ordinal]);
                    case DEATH_MESSAGE_VISIBILITY ->
                            () ->
                                    team.setDeathMessageVisibility(
                                            TeamBridge.Visibility.values()[ordinal]);
                    case COLLISION_RULE ->
                            () -> team.setCollision(TeamBridge.Collision.values()[ordinal]);
                };
        write("Team#setOption", change);
    }

    // ---- Members --------------------------------------------------------------------------

    @Override
    public Set<String> getEntries() {
        return ImmutableSet.copyOf(live().entries());
    }

    @Override
    public Set<OfflinePlayer> getPlayers() {
        ImmutableSet.Builder<OfflinePlayer> players = ImmutableSet.builder();
        live().entries().forEach(entry -> players.add(scoreboard.server().getOfflinePlayer(entry)));
        return players.build();
    }

    @Override
    public int getSize() {
        return live().entries().size();
    }

    @Override
    public boolean hasEntry(String entry) {
        checkArgument(entry != null, "Entry cannot be null");
        return live().entries().contains(entry);
    }

    @Override
    public boolean hasPlayer(OfflinePlayer player) {
        checkArgument(player != null, "OfflinePlayer cannot be null");
        return hasEntry(ScoreboardSupport.entry(player));
    }

    @Override
    public boolean hasEntity(Entity entity) {
        checkArgument(entity != null, "Entity cannot be null");
        return hasEntry(ScoreboardSupport.entry(entity));
    }

    @Override
    public void addEntry(String entry) {
        checkArgument(entry != null, "Entry cannot be null");
        List<String> entries = List.of(entry);
        write("Team#addEntry", () -> team.addEntries(entries));
    }

    @Override
    public void addPlayer(OfflinePlayer player) {
        checkArgument(player != null, "OfflinePlayer cannot be null");
        addEntry(ScoreboardSupport.entry(player));
    }

    @Override
    public void addEntity(Entity entity) {
        checkArgument(entity != null, "Entity cannot be null");
        addEntry(ScoreboardSupport.entry(entity));
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"}) // the generated stub erases the type argument
    public void addEntries(Collection entries) {
        checkArgument(entries != null, "Entries cannot be null");
        List<String> copy = new ArrayList<>(entries);
        // Before anything changes: a null entry would break every save of the scoreboard.
        for (String entry : copy) {
            checkArgument(entry != null, "Entry cannot be null");
        }
        write("Team#addEntries", () -> team.addEntries(copy));
    }

    @Override
    public void addEntries(String... entries) {
        addEntries(java.util.Arrays.asList(entries));
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"}) // the generated stub erases the type argument
    public void addEntities(Collection entities) {
        addEntries(((Collection<Entity>) entities).stream().map(ScoreboardSupport::entry).toList());
    }

    @Override
    public void addEntities(Entity... entities) {
        addEntities(java.util.Arrays.asList(entities));
    }

    @Override
    public boolean removeEntry(String entry) {
        checkArgument(entry != null, "Entry cannot be null");
        return remove(List.of(entry));
    }

    @Override
    public boolean removePlayer(OfflinePlayer player) {
        checkArgument(player != null, "OfflinePlayer cannot be null");
        return removeEntry(ScoreboardSupport.entry(player));
    }

    @Override
    public boolean removeEntity(Entity entity) {
        checkArgument(entity != null, "Entity cannot be null");
        return removeEntry(ScoreboardSupport.entry(entity));
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"}) // the generated stub erases the type argument
    public boolean removeEntries(Collection entries) {
        checkArgument(entries != null, "Entry cannot be null");
        return remove(new ArrayList<>(entries));
    }

    @Override
    public boolean removeEntries(String... entries) {
        return removeEntries(java.util.Arrays.asList(entries));
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"}) // the generated stub erases the type argument
    public boolean removeEntities(Collection entities) {
        return removeEntries(
                ((Collection<Entity>) entities).stream().map(ScoreboardSupport::entry).toList());
    }

    @Override
    public boolean removeEntities(Entity... entities) {
        return removeEntities(java.util.Arrays.asList(entities));
    }

    private boolean remove(List<String> entries) {
        live();
        return ScoreboardSupport.answering(
                scoreboard.server(),
                "scoreboard team entry removal",
                () -> live().removeEntries(entries));
    }

    @Override
    public void unregister() {
        write("Team#unregister", team::unregister);
    }

    /** The online members. */
    @Override
    public Iterable<? extends Audience> audiences() {
        List<Audience> online = new ArrayList<>();
        for (String entry : live().entries()) {
            Player player = scoreboard.server().getPlayerExact(entry);
            if (player != null) {
                online.add(player);
            }
        }
        return online;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisTeam that && that.team.equals(team);
    }

    @Override
    public int hashCode() {
        return team.hashCode();
    }
}
