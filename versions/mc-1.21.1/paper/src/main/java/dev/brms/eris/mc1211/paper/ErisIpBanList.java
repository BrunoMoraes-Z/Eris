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
import java.util.Optional;
import java.util.Set;
import org.bukkit.BanEntry;
import org.bukkit.ban.IpBanList;

/**
 * Paper's {@code CraftIpBanList} (build 133) over {@link ServerInfoBridge}: the entries are
 * snapshots without the expired bans. Reads and writes work from any thread: off the server thread
 * they wait for the next tick, where the game's list (a plain map) is safe to use (see {@link
 * ErisServer#readOnMainThread}).
 */
@SuppressWarnings({"unchecked", "rawtypes", "deprecation"})
final class ErisIpBanList implements IpBanList {

    private static final String WRITE = "ban list write";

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
        Preconditions.checkArgument(target != null, "Ban target cannot be null");
        var ban =
                new dev.brms.eris.bridge.BanEntry(
                        target,
                        reason,
                        source,
                        Instant.now(),
                        Optional.ofNullable(expires)
                                .map(date -> Instant.ofEpochMilli(date.getTime())));
        return server.writeOnMainThread(WRITE, () -> write(ban));
    }

    @Override
    public BanEntry<InetAddress> addBan(
            InetAddress target, String reason, Date expires, String source) {
        return addBan(address(target), reason, expires, source);
    }

    @Override
    public BanEntry<InetAddress> addBan(
            InetAddress target, String reason, Instant expires, String source) {
        return addBan(target, reason, expires == null ? null : Date.from(expires), source);
    }

    @Override
    public BanEntry<InetAddress> addBan(
            InetAddress target, String reason, Duration duration, String source) {
        return addBan(
                target, reason, duration == null ? null : Instant.now().plus(duration), source);
    }

    @Override
    public void pardon(String target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        server.writeOnMainThread(WRITE, () -> server.bridge().serverInfo().pardonIp(target));
    }

    @Override
    public void pardon(InetAddress target) {
        pardon(address(target));
    }

    /** On the server thread; the address is not validated, as on Paper. */
    private BanEntry<InetAddress> write(dev.brms.eris.bridge.BanEntry ban) {
        server.bridge().serverInfo().banIp(ban);
        if (ban.target().indexOf(':') >= 0) {
            server.getLogger()
                    .warning(
                            "[Eris] The IPv6 ban of "
                                    + ban.target()
                                    + " is saved but never matches at login: the game cuts the"
                                    + " address at the first colon, on Paper too");
        }
        for (dev.brms.eris.bridge.BanEntry stored : server.bridge().serverInfo().bannedIps()) {
            if (stored.target().equals(ban.target())) {
                return new Entry(stored);
            }
        }
        // It had already ended: Paper still hands the plugin the entry it wrote.
        return new Entry(Bans.defaulted(ban));
    }

    /** As {@code CraftIpBanEntry}: the setters change this copy only; {@code save} writes it. */
    private final class Entry extends Bans.Entry<InetAddress> {

        Entry(dev.brms.eris.bridge.BanEntry entry) {
            super(entry);
        }

        @Override
        public InetAddress getBanTarget() {
            return InetAddresses.forString(getTarget());
        }

        @Override
        public void save() {
            var ban = values();
            server.writeOnMainThread(WRITE, () -> write(ban));
        }

        @Override
        public void remove() {
            pardon(getTarget());
        }
    }
}
