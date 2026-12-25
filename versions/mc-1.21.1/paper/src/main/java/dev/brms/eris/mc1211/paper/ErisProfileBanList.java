// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableSet;
import dev.brms.eris.bridge.ProfileBan;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.meta.config.ErisConfigDefaults;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.bukkit.BanEntry;
import org.bukkit.ban.ProfileBanList;

/**
 * Paper's {@code CraftProfileBanList} (build 133) over {@code ServerInfoBridge}, for {@code NAME}
 * and {@code PROFILE} (ADR-052). The game keys its list by UUID; a call that takes a name finds the
 * UUID with {@code ProfileBridge#currentOwner}, which never touches the network, and an unknown
 * name on a server with Mojang identities waits in {@link PendingBans}. Every operation runs as one
 * unit on the server thread; off it the caller waits for the next tick.
 */
@SuppressWarnings({"unchecked", "rawtypes", "deprecation"})
final class ErisProfileBanList implements ProfileBanList {

    private static final String READ = "ban list read";
    private static final String WRITE = "ban list write";

    private final ErisServer server;

    ErisProfileBanList(ErisServer server) {
        this.server = server;
    }

    // ---- by name ----------------------------------------------------------------------------

    @Override
    public BanEntry<PlayerProfile> getBanEntry(String target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        return read(() -> entryByName(target));
    }

    @Override
    public boolean isBanned(String target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        return read(() -> {
            UUID uuid = identify(target);
            return uuid != null ? banned(uuid) : entryByName(target) != null;
        });
    }

    @Override
    public void pardon(String target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        write(() -> {
            pardonName(target);
            return null;
        });
    }

    @Override
    public BanEntry<PlayerProfile> addBan(
            String target, String reason, Date expires, String source) {
        Preconditions.checkArgument(target != null, "Ban target cannot be null");
        Instant end = instant(expires);
        return write(() -> {
            UUID uuid = uuidOfText(target);
            if (uuid != null) {
                return ban(uuid, "", reason, source, Instant.now(), end);
            }
            return banName(target, reason, source, end);
        });
    }

    // ---- by profile -------------------------------------------------------------------------

    @Override
    public BanEntry<PlayerProfile> addBan(
            PlayerProfile target, String reason, Date expires, String source) {
        Preconditions.checkArgument(target != null, "PlayerProfile cannot be null");
        Preconditions.checkArgument(
                target.getId() != null, "The PlayerProfile UUID cannot be null");
        return addProfile(
                target.getId(), target.getName(), unprovenName(target), reason, expires, source);
    }

    @Override
    public BanEntry<PlayerProfile> addBan(
            org.bukkit.profile.PlayerProfile target, String reason, Date expires, String source) {
        Preconditions.checkArgument(target != null, "PlayerProfile cannot be null");
        Preconditions.checkArgument(
                target.getUniqueId() != null, "The PlayerProfile UUID cannot be null");
        return addProfile(
                target.getUniqueId(),
                target.getName(),
                unprovenName(target),
                reason,
                expires,
                source);
    }

    @Override
    public BanEntry<PlayerProfile> addBan(
            PlayerProfile target, String reason, Instant expires, String source) {
        return addBan(target, reason, date(expires), source);
    }

    @Override
    public BanEntry<PlayerProfile> addBan(
            PlayerProfile target, String reason, Duration duration, String source) {
        return addBan(target, reason, end(duration), source);
    }

    @Override
    public BanEntry<PlayerProfile> addBan(
            org.bukkit.profile.PlayerProfile target,
            String reason,
            Instant expires,
            String source) {
        return addBan(target, reason, date(expires), source);
    }

    @Override
    public BanEntry<PlayerProfile> addBan(
            org.bukkit.profile.PlayerProfile target,
            String reason,
            Duration duration,
            String source) {
        return addBan(target, reason, end(duration), source);
    }

    /** A profile with a UUID; null when the ban waits for Mojang. */
    BanEntry<PlayerProfile> addProfile(
            UUID uuid, String name, String reason, Date expires, String source) {
        return addProfile(uuid, name, null, reason, expires, source);
    }

    private BanEntry<PlayerProfile> addProfile(
            UUID uuid,
            String name,
            String unprovenName,
            String reason,
            Date expires,
            String source) {
        Instant end = instant(expires);
        return write(() -> {
            if (unprovenName != null) {
                return banName(unprovenName, reason, source, end);
            }
            return standsForName(uuid, name)
                    ? banName(name, reason, source, end)
                    : ban(uuid, name, reason, source, Instant.now(), end);
        });
    }

    private static String unprovenName(Object profile) {
        return profile instanceof ErisPlayerProfile ours ? ours.unprovenName() : null;
    }

    /** A connected (or once connected) player: the object is the identity, never its name. */
    BanEntry<PlayerProfile> addPlayer(
            UUID uuid, String name, String reason, Date expires, String source) {
        Instant end = instant(expires);
        return write(() -> ban(uuid, name, reason, source, Instant.now(), end));
    }

    @Override
    public BanEntry<PlayerProfile> getBanEntry(PlayerProfile target) {
        Preconditions.checkArgument(target != null, "target cannot be null");
        return entryOfProfile(target.getId(), target.getName());
    }

    @Override
    public BanEntry<PlayerProfile> getBanEntry(org.bukkit.profile.PlayerProfile target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        return entryOfProfile(target.getUniqueId(), target.getName());
    }

    @Override
    public boolean isBanned(PlayerProfile target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        return isBannedProfile(target.getId(), target.getName());
    }

    @Override
    public boolean isBanned(org.bukkit.profile.PlayerProfile target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        return isBannedProfile(target.getUniqueId(), target.getName());
    }

    @Override
    public void pardon(PlayerProfile target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        pardonOfProfile(target.getId(), target.getName(), unprovenName(target));
    }

    @Override
    public void pardon(org.bukkit.profile.PlayerProfile target) {
        Preconditions.checkArgument(target != null, "Target cannot be null");
        pardonOfProfile(target.getUniqueId(), target.getName(), unprovenName(target));
    }

    private BanEntry<PlayerProfile> entryOfProfile(UUID uuid, String name) {
        if (uuid == null) {
            return null;
        }
        return read(() -> standsForName(uuid, name) ? entryByName(name) : entry(uuid));
    }

    private boolean isBannedProfile(UUID uuid, String name) {
        if (uuid == null) {
            return false;
        }
        return read(() -> standsForName(uuid, name) ? entryByName(name) != null : banned(uuid));
    }

    private void pardonOfProfile(UUID uuid, String name, String unprovenName) {
        if (uuid == null) {
            return;
        }
        write(() -> {
            if (unprovenName != null) {
                pardonName(unprovenName);
            } else if (standsForName(uuid, name)) {
                pardonName(name);
            } else {
                pardonUuid(uuid);
            }
            return null;
        });
    }

    // ---- the whole list ---------------------------------------------------------------------

    @Override
    public Set getEntries() {
        ImmutableSet.Builder<BanEntry<PlayerProfile>> entries = ImmutableSet.builder();
        for (ProfileBan ban : read(this::bans)) {
            entries.add(new Entry(ban));
        }
        return entries.build();
    }

    @Override
    public Set<BanEntry> getBanEntries() {
        return getEntries();
    }

    // ---- on the server thread ---------------------------------------------------------------

    private List<ProfileBan> bans() {
        return server.bridge().serverInfo().profileBans();
    }

    private BanEntry<PlayerProfile> entry(UUID uuid) {
        for (ProfileBan ban : bans()) {
            if (ban.uuid().equals(uuid)) {
                return new Entry(ban);
            }
        }
        return null;
    }

    private boolean banned(UUID uuid) {
        boolean banned = server.bridge().offlinePlayers().byUuid(uuid).isBanned();
        server.playerCache().of(uuid).banned = banned;
        return banned;
    }

    /** The UUID a name means right now: a UUID written as text, or the name's current holder. */
    private UUID identify(String target) {
        UUID uuid = uuidOfText(target);
        if (uuid != null) {
            return uuid;
        }
        return server.bridge().profiles().currentOwner(target).map(ProfileData::uuid).orElse(null);
    }

    /** With no known holder of the name, the newest ban stored under it. */
    private BanEntry<PlayerProfile> entryByName(String target) {
        UUID uuid = identify(target);
        if (uuid != null) {
            return entry(uuid);
        }
        return stored(target).stream()
                .max(Comparator.comparing(ban -> ban.entry().created()))
                .map(Entry::new)
                .orElse(null);
    }

    private List<ProfileBan> stored(String name) {
        return bans().stream().filter(ban -> ban.entry().target().equalsIgnoreCase(name)).toList();
    }

    private BanEntry<PlayerProfile> banName(
            String name, String reason, String source, Instant end) {
        Optional<ProfileData> owner = server.bridge().profiles().currentOwner(name);
        if (owner.isPresent()) {
            server.pendingBans().cancel(name); // this call replaces the waiting one
            return ban(owner.get().uuid(), owner.get().name(), reason, source, Instant.now(), end);
        }
        if (mojangIdentity()) {
            server.pendingBans().ban(name, reason, source, end);
            return null;
        }
        server.pendingBans().cancel(name);
        UUID offline = offlineUuid(name);
        warnOfOtherUuid(name, offline);
        return ban(offline, name, reason, source, Instant.now(), end);
    }

    /** A login plugin may give other UUIDs without a proxy flag: then this ban stops nobody. */
    private void warnOfOtherUuid(String name, UUID offline) {
        server.bridge()
                .profiles()
                .cached(name)
                .map(ProfileData::uuid)
                .filter(other -> !other.equals(offline))
                .ifPresent(other ->
                        server.getLogger()
                                .warning(
                                        "[Eris] Banned the offline UUID of '"
                                                + name
                                                + "', but "
                                                + other
                                                + " is also recorded under that name. If that is the"
                                                + " player, ban by UUID"));
    }

    /** Writes one ban and saves. */
    BanEntry<PlayerProfile> ban(
            UUID uuid, String name, String reason, String source, Instant created, Instant end) {
        String target = name == null ? "" : name;
        var written =
                new dev.brms.eris.bridge.BanEntry(
                        target, reason, source, created, Optional.ofNullable(end));
        server.bridge().serverInfo().banProfile(new ProfileBan(uuid, written));
        server.playerCache().of(uuid).banned = end == null || end.isAfter(Instant.now());
        BanEntry<PlayerProfile> entry = entry(uuid);
        // Absent when it had already ended: Paper still hands the plugin the entry it wrote.
        return entry != null ? entry : new Entry(new ProfileBan(uuid, Bans.defaulted(written)));
    }

    private void pardonUuid(UUID uuid) {
        server.bridge().serverInfo().pardonProfile(uuid);
        server.pendingBans().pardoned(uuid);
        server.playerCache().of(uuid).banned = false;
    }

    private void pardonName(String name) {
        boolean cancelled = server.pendingBans().cancel(name);
        UUID uuid = identify(name);
        if (uuid != null) {
            pardonUuid(uuid);
            return;
        }
        List<ProfileBan> matches = stored(name);
        if (matches.size() == 1) {
            pardonUuid(matches.get(0).uuid());
        } else if (matches.size() > 1) {
            server.getLogger()
                    .warning(
                            "[Eris] Nothing was pardoned: several bans are stored under the name '"
                                    + name
                                    + "'. Pardon one by UUID: "
                                    + matches.stream()
                                            .map(ban -> ban.uuid().toString())
                                            .collect(Collectors.joining(", ")));
        } else if (!cancelled) {
            server.pendingBans().nothingToPardon(name);
        }
    }

    // ---- identity ---------------------------------------------------------------------------

    /**
     * Whether a profile is only a name: on a server with Mojang identities the offline UUID of its
     * own name comes from {@code getOfflinePlayer(<unknown name>)} and a ban of it stops nobody.
     */
    private boolean standsForName(UUID uuid, String name) {
        return name != null
                && !name.isEmpty()
                && uuid.equals(offlineUuid(name))
                && mojangIdentity()
                && server.objects().onlinePlayer(uuid) == null;
    }

    /** Paper's {@code isProxyOnlineMode}. */
    private boolean mojangIdentity() {
        ServerSettings settings = server.settings();
        return server.bridge().serverInfo().onlineMode()
                || settings.bool(
                        ErisConfigDefaults.PROXY, "bungeecord", ErisConfigDefaults.PROXY_BUNGEECORD)
                || settings.bool(
                                ErisConfigDefaults.PROXY_VELOCITY,
                                "enabled",
                                ErisConfigDefaults.PROXY_VELOCITY_ENABLED)
                        && settings.bool(
                                ErisConfigDefaults.PROXY_VELOCITY,
                                "online-mode",
                                ErisConfigDefaults.PROXY_VELOCITY_ONLINE_MODE);
    }

    static UUID offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /** As Paper's {@code getProfile(String)}; a user name never parses as a UUID. */
    private static UUID uuidOfText(String text) {
        if (text.indexOf('-') < 0) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
    }

    // ---- threads and dates ------------------------------------------------------------------

    private <T> T read(Supplier<T> action) {
        return server.readOnMainThread(READ, action);
    }

    private <T> T write(Supplier<T> action) {
        return server.writeOnMainThread(WRITE, action);
    }

    private static Instant instant(Date date) {
        return date == null ? null : Instant.ofEpochMilli(date.getTime());
    }

    private static Date date(Instant instant) {
        return instant == null ? null : Date.from(instant);
    }

    private static Date end(Duration duration) {
        return duration == null ? null : Date.from(Instant.now().plus(duration));
    }

    /** As {@code CraftProfileBanEntry}: the setters change this copy only; {@code save} writes. */
    private final class Entry extends Bans.Entry<PlayerProfile> {

        private final UUID uuid;

        Entry(ProfileBan ban) {
            super(ban.entry());
            this.uuid = ban.uuid();
        }

        @Override
        public PlayerProfile getBanTarget() {
            return server.objects().profile(uuid, getTarget().isEmpty() ? null : getTarget());
        }

        @Override
        public void save() {
            dev.brms.eris.bridge.BanEntry values = values();
            write(() ->
                    ban(
                            uuid,
                            values.target(),
                            values.reason(),
                            values.source(),
                            values.created(),
                            values.expires().orElse(null)));
        }

        @Override
        public void remove() {
            write(() -> {
                pardonUuid(uuid);
                return null;
            });
        }
    }
}
