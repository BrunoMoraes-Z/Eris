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
import org.bukkit.configuration.serialization.SerializableAs;
import org.bukkit.entity.Player;

/**
 * A player that may be offline, identified by its UUID. Instances are cheap and not cached:
 * equality is by UUID, as in Paper. Created only through {@link ErisObjects}.
 */
@SuppressWarnings({"unchecked", "rawtypes", "deprecation"}) // inherited stubs use erased signatures
@SerializableAs("Player")
public final class ErisOfflinePlayer extends UnsupportedOfflinePlayer {

    private final OfflineView view;

    /** The name this was found by, when nothing proves the UUID still holds it; else null. */
    private final String unprovenName;

    ErisOfflinePlayer(ErisServer server, UUID uuid, String nameHint) {
        this(server, uuid, nameHint, null);
    }

    ErisOfflinePlayer(ErisServer server, UUID uuid, String nameHint, String unprovenName) {
        this.view = new OfflineView(server, uuid, nameHint);
        this.unprovenName = unprovenName;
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

    // Paper's CraftOfflinePlayer: a ban never kicks. Null when it waits for Mojang (ADR-054).
    @Override
    public BanEntry ban(String reason, Date expires, String source) {
        ErisProfileBanList list = new ErisProfileBanList(view.server());
        return unprovenName != null
                ? list.addBan(unprovenName, reason, expires, source)
                : list.addProfile(getUniqueId(), getName(), reason, expires, source);
    }

    @Override
    public BanEntry ban(String reason, Instant expires, String source) {
        return ban(reason, expires == null ? null : Date.from(expires), source);
    }

    @Override
    public BanEntry ban(String reason, Duration duration, String source) {
        return ban(reason, duration == null ? null : Instant.now().plus(duration), source);
    }

    /** The API default bans by name; this bans this player's own profile (ADR-054). */
    @Override
    public BanEntry banPlayer(String reason, Date expires, String source, boolean kickIfOnline) {
        BanEntry entry = ban(reason, expires, source);
        // Kick whoever was banned, which for an unproven name need not be this UUID.
        if (kickIfOnline && entry != null) {
            UUID banned = ((PlayerProfile) entry.getBanTarget()).getId();
            Player target = view.server().objects().onlinePlayer(banned);
            if (target != null) {
                target.kickPlayer(reason);
            }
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
        PlayerProfile profile = view.profile();
        if (unprovenName != null) {
            ((ErisPlayerProfile) profile).unproven(unprovenName);
        }
        return profile;
    }

    @Override
    public Map<String, Object> serialize() {
        return view.serialize();
    }

    /**
     * Called by Bukkit's configuration serialization. As Paper's {@code
     * CraftOfflinePlayer#deserialize}: an online player is saved by name, an offline one by UUID.
     */
    public static OfflinePlayer deserialize(Map<String, Object> map) {
        Object name = map.get("name");
        return name != null
                ? org.bukkit.Bukkit.getServer().getOfflinePlayer((String) name)
                : org.bukkit.Bukkit.getServer()
                        .getOfflinePlayer(UUID.fromString((String) map.get("UUID")));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof OfflinePlayer player
                && !(player instanceof ErisMachinePlayer)
                && getUniqueId().equals(player.getUniqueId());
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
