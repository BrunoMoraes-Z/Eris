// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableSet;
import com.google.common.net.InetAddresses;
import dev.brms.eris.bridge.ServerInfoBridge;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Set;
import org.bukkit.BanEntry;
import org.bukkit.ban.IpBanList;

/**
 * The read side of Paper's {@code CraftIpBanList} (build 133) over {@link ServerInfoBridge}: the
 * entries are snapshots without the expired bans. Adding, pardoning, saving and removing need a
 * bridge write that does not exist yet and throw {@link UnsupportedOperationException}. Unlike
 * Paper's, the reads are restricted to the server thread, as the bridge's ban reads are.
 */
@SuppressWarnings({"unchecked", "rawtypes", "deprecation"})
final class ErisIpBanList implements IpBanList {

    private final ServerInfoBridge info;

    ErisIpBanList(ServerInfoBridge info) {
        this.info = info;
    }

    @Override
    public BanEntry<InetAddress> getBanEntry(String target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        for (dev.brms.eris.bridge.BanEntry entry : info.bannedIps()) {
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
        for (dev.brms.eris.bridge.BanEntry entry : info.bannedIps()) {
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
        Preconditions.checkArgument(target != null, "Target cannot be null");
        return info.isIpBanned(target);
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
