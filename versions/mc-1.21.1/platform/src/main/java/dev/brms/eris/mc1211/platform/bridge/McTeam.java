// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.TeamBridge;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

/** One {@link PlayerTeam} of a {@link McScoreboard}. */
final class McTeam implements TeamBridge {

    private final McScoreboard owner;
    private final PlayerTeam team;

    McTeam(McScoreboard owner, PlayerTeam team) {
        this.owner = owner;
        this.team = team;
    }

    @Override
    public boolean registered() {
        return McBossBars.read(() -> board().getPlayerTeam(team.getName()), null) == team;
    }

    @Override
    public String name() {
        return team.getName();
    }

    @Override
    public String displayNameJson() {
        return owner.json(team.getDisplayName());
    }

    @Override
    public void setDisplayNameJson(String componentJson) {
        write("team name").setDisplayName(owner.component(componentJson));
    }

    @Override
    public String prefixJson() {
        return owner.json(team.getPlayerPrefix());
    }

    @Override
    public void setPrefixJson(String componentJson) {
        write("team prefix").setPlayerPrefix(owner.component(componentJson));
    }

    @Override
    public String suffixJson() {
        return owner.json(team.getPlayerSuffix());
    }

    @Override
    public void setSuffixJson(String componentJson) {
        write("team suffix").setPlayerSuffix(owner.component(componentJson));
    }

    @Override
    public Color color() {
        return Color.valueOf(team.getColor().name());
    }

    @Override
    public void setColor(Color color) {
        write("team color").setColor(ChatFormatting.valueOf(color.name()));
    }

    @Override
    public boolean friendlyFire() {
        return team.isAllowFriendlyFire();
    }

    @Override
    public void setFriendlyFire(boolean allowed) {
        write("team friendly fire").setAllowFriendlyFire(allowed);
    }

    @Override
    public boolean seesFriendlyInvisibles() {
        return team.canSeeFriendlyInvisibles();
    }

    @Override
    public void setSeesFriendlyInvisibles(boolean sees) {
        write("team invisibles").setSeeFriendlyInvisibles(sees);
    }

    @Override
    public Visibility nameTagVisibility() {
        return Visibility.valueOf(team.getNameTagVisibility().name());
    }

    @Override
    public void setNameTagVisibility(Visibility visibility) {
        write("team name tag").setNameTagVisibility(Team.Visibility.valueOf(visibility.name()));
    }

    @Override
    public Visibility deathMessageVisibility() {
        return Visibility.valueOf(team.getDeathMessageVisibility().name());
    }

    @Override
    public void setDeathMessageVisibility(Visibility visibility) {
        write("team death message")
                .setDeathMessageVisibility(Team.Visibility.valueOf(visibility.name()));
    }

    @Override
    public Collision collision() {
        return Collision.valueOf(team.getCollisionRule().name());
    }

    @Override
    public void setCollision(Collision collision) {
        write("team collision").setCollisionRule(Team.CollisionRule.valueOf(collision.name()));
    }

    @Override
    public Set<String> entries() {
        return Set.copyOf(
                McBossBars.read(() -> McBossBars.<String>copy(team.getPlayers()), List.of()));
    }

    @Override
    public void addEntries(Collection<String> entries) {
        PlayerTeam target = write("team entries");
        // The game would store a null entry, and every later save of the scoreboard would throw.
        for (String entry : entries) {
            if (entry == null) {
                throw new IllegalArgumentException("Entry cannot be null");
            }
        }
        for (String entry : entries) {
            board().addPlayerToTeam(entry, target);
        }
    }

    @Override
    public boolean removeEntries(Collection<String> entries) {
        PlayerTeam target = write("team entries");
        boolean removed = false;
        for (String entry : entries) {
            if (board().getPlayersTeam(entry) == target) {
                board().removePlayerFromTeam(entry, target);
                removed = true;
            }
        }
        return removed;
    }

    @Override
    public void unregister() {
        board().removePlayerTeam(write("team removal"));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof McTeam that && that.team == team;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(team);
    }

    private Scoreboard board() {
        return owner.board();
    }

    private PlayerTeam write(String operation) {
        owner.bridge().requireMainThread(operation);
        if (!registered()) {
            throw new IllegalStateException("Unregistered scoreboard component");
        }
        return team;
    }
}
