// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableSet;
import com.google.common.net.InetAddresses;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.bukkit.BanEntry;
import org.bukkit.ban.IpBanList;

/**
 * The read side of Paper's {@code CraftIpBanList} (build 133) over {@link ServerInfoBridge}: the
 * entries are snapshots without the expired bans. Adding, pardoning, saving and removing need a
 * bridge write that does not exist yet and throw {@link UnsupportedOperationException}. Reads work
 * from any thread: off the server thread they wait for the next tick, where the game's list (a
 * plain map) is safe to read (see {@link ErisServer#readOnMainThread}).
 */
@SuppressWarnings({"unchecked", "rawtypes", "deprecation"})
final class ErisIpBanList implements IpBanList {

    private final ErisServer server;

    ErisIpBanList(ErisServer server) {
        this.server = server;
    }

    private List<dev.brms.eris.bridge.BanEntry> bans() {
        return server.readOnMainThread(
                "ban list read", () -> server.bridge().serverInfo().bannedIps());
    }

    @Override
    public BanEntry<InetAddress> getBanEntry(String target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        for (dev.brms.eris.bridge.BanEntry entry : bans()) {
            if (entry.target().equals(target)) {
                return new Entry(entry);
            }
        }
        return null;
    }

    @Override
    public BanEntry<InetAddress> getBanEntry(InetAddress target) {
        return getBanEntry(address(target));
    }

    @Override
    public Set getEntries() {
        ImmutableSet.Builder<BanEntry<InetAddress>> entries = ImmutableSet.builder();
        for (dev.brms.eris.bridge.BanEntry entry : bans()) {
            entries.add(new Entry(entry));
        }
        return entries.build();
    }

    @Override
    public Set<BanEntry> getBanEntries() {
        return getEntries();
    }

    @Override
    public boolean isBanned(String target) {
        // Not ServerInfoBridge#isIpBanned: the game's lookup counts a ban that has expired.
        return getBanEntry(target) != null;
    }

    @Override
    public boolean isBanned(InetAddress target) {
        return isBanned(address(target));
    }

    private static String address(InetAddress target) {
        return target == null ? null : InetAddresses.toAddrString(target);
    }

    @Override
    public BanEntry<InetAddress> addBan(String target, String reason, Date expires, String source) {
        throw Unsupported.method("IpBanList#addBan");
    }

    @Override
    public BanEntry<InetAddress> addBan(
            InetAddress target, String reason, Date expires, String source) {
        throw Unsupported.method("IpBanList#addBan");
    }

    @Override
    public BanEntry<InetAddress> addBan(
            InetAddress target, String reason, Instant expires, String source) {
        throw Unsupported.method("IpBanList#addBan");
    }

    @Override
    public BanEntry<InetAddress> addBan(
            InetAddress target, String reason, Duration duration, String source) {
        throw Unsupported.method("IpBanList#addBan");
    }

    @Override
    public void pardon(String target) {
        throw Unsupported.method("IpBanList#pardon");
    }

    @Override
    public void pardon(InetAddress target) {
        throw Unsupported.method("IpBanList#pardon");
    }

    /** As {@code CraftIpBanEntry}: the setters change this copy only; {@code save} writes it. */
    private static final class Entry implements BanEntry<InetAddress> {

        private final String target;
        private Date created;
        private Date expiration;
        private String source;
        private String reason;

        Entry(dev.brms.eris.bridge.BanEntry entry) {
            this.target = entry.target();
            this.created = Date.from(entry.created());
            this.expiration = entry.expires().map(Date::from).orElse(null);
            this.source = entry.source();
            this.reason = entry.reason();
        }

        @Override
        public String getTarget() {
            return target;
        }

        @Override
        public InetAddress getBanTarget() {
            return InetAddresses.forString(target);
        }

        @Override
        public Date getCreated() {
            return created == null ? null : (Date) created.clone();
        }

        @Override
        public void setCreated(Date value) {
            this.created = value;
        }

        @Override
        public String getSource() {
            return source;
        }

        @Override
        public void setSource(String value) {
            this.source = value;
        }

        @Override
        public Date getExpiration() {
            return expiration == null ? null : (Date) expiration.clone();
        }

        @Override
        public void setExpiration(Date value) {
            this.expiration = value;
        }

        @Override
        public String getReason() {
            return reason;
        }

        @Override
        public void setReason(String value) {
            this.reason = value;
        }

        @Override
        public void save() {
            throw Unsupported.method("BanEntry#save");
        }

        @Override
        public void remove() {
            throw Unsupported.method("BanEntry#remove");
        }
    }
}
