// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.mc1211.paper.generated.UnsupportedOfflinePlayer;
import java.util.Map;
import java.util.UUID;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * A player that may be offline, identified by its UUID. Instances are cheap and not cached:
 * equality is by UUID, as in Paper. Created only through {@link ErisObjects}.
 */
@SuppressWarnings("unchecked") // inherited stubs use erased signatures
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
