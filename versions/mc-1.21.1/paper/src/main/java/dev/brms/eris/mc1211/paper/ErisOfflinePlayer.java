// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.mc1211.paper.generated.UnsupportedOfflinePlayer;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import org.bukkit.BanEntry;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * A player that may be offline, identified by its UUID. Instances are cheap and not cached:
 * equality is by UUID, as in Paper. Created only through {@link ErisObjects}.
 */
@SuppressWarnings({"unchecked", "rawtypes", "deprecation"}) // inherited stubs use erased signatures
final class ErisOfflinePlayer extends UnsupportedOfflinePlayer {

    private final OfflineView view;

    ErisOfflinePlayer(ErisServer server, UUID uuid, String nameHint) {
        this.view = new OfflineView(server, uuid, nameHint);
    }

    @Override
    public UUID getUniqueId() {
        return view.uuid();
    }

    @Override
    public String getName() {
        return view.name();
    }

    @Override
    public boolean isOnline() {
        return view.onlinePlayer() != null;
    }

    @Override
    public boolean isConnected() {
        return isOnline();
    }

    @Override
    public Player getPlayer() {
        return view.onlinePlayer();
    }

    @Override
    public boolean isOp() {
        return view.isOp();
    }

    @Override
    public void setOp(boolean value) {
        view.setOp(value);
    }

    @Override
    public boolean isBanned() {
        return view.isBanned();
    }

    // Paper's CraftOfflinePlayer: a ban never kicks. Null when it waits for Mojang (ADR-052).
    @Override
    public BanEntry ban(String reason, Date expires, String source) {
        return new ErisProfileBanList(view.server())
                .addProfile(getUniqueId(), getName(), reason, expires, source);
    }

    @Override
    public BanEntry ban(String reason, Instant expires, String source) {
        return ban(reason, expires == null ? null : Date.from(expires), source);
    }

    @Override
    public BanEntry ban(String reason, Duration duration, String source) {
        return ban(reason, duration == null ? null : Instant.now().plus(duration), source);
    }

    /** The API default bans by name; this bans this player's own profile (ADR-052). */
    @Override
    public BanEntry banPlayer(String reason, Date expires, String source, boolean kickIfOnline) {
        BanEntry entry = ban(reason, expires, source);
        if (kickIfOnline && isOnline()) {
            getPlayer().kickPlayer(reason);
        }
        return entry;
    }

    @Override
    public boolean isWhitelisted() {
        return view.isWhitelisted();
    }

    @Override
    public void setWhitelisted(boolean value) {
        view.setWhitelisted(value);
    }

    @Override
    public boolean hasPlayedBefore() {
        return view.hasPlayedBefore();
    }

    @Override
    public long getFirstPlayed() {
        return view.firstPlayed();
    }

    @Override
    public long getLastPlayed() {
        return view.lastPlayed();
    }

    @Override
    public long getLastLogin() {
        return view.lastPlayed();
    }

    @Override
    public long getLastSeen() {
        return view.lastPlayed();
    }

    @Override
    public PlayerProfile getPlayerProfile() {
        return view.profile();
    }

    @Override
    public Map<String, Object> serialize() {
        return view.serialize();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof OfflinePlayer player && getUniqueId().equals(player.getUniqueId());
    }

    @Override
    public int hashCode() {
        return getUniqueId().hashCode();
    }

    @Override
    public String toString() {
        return "ErisOfflinePlayer{" + getUniqueId() + "}";
    }
}
