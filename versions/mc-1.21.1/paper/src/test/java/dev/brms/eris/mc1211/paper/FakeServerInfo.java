// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BanEntry;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ProfileBan;
import dev.brms.eris.bridge.ServerInfoBridge;
import dev.brms.eris.bridge.TickStats;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Fixed server facts, with broadcasts delivered to the fake players and the console. */
final class FakeServerInfo implements ServerInfoBridge {
    // ADR-072.
    volatile dev.brms.eris.bridge.ServerSettings settings =
            dev.brms.eris.bridge.ServerSettings.DEFAULTS;
    volatile boolean kicksUnlisted;
    volatile boolean stopAsked;

    @Override
    public dev.brms.eris.bridge.ServerSettings settings() {
        return settings;
    }

    @Override
    public boolean kicksUnlisted() {
        return kicksUnlisted;
    }

    @Override
    public void setKicksUnlisted(boolean kicks) {
        kicksUnlisted = kicks;
    }

    @Override
    public void stop() {
        stopAsked = true;
    }

    long[] tickTimes = {1L, 2L};
    final List<dev.brms.eris.bridge.DataPackInfo> dataPacks = new ArrayList<>();

    /** The writes of ADR-072, as "name value". */
    final List<String> writes = new ArrayList<>();

    @Override
    public long[] tickTimes() {
        return tickTimes.clone();
    }

    @Override
    public List<dev.brms.eris.bridge.DataPackInfo> dataPacks() {
        game.requireMain("data pack read");
        return List.copyOf(dataPacks);
    }

    private void wrote(String what) {
        game.requireMain(what);
        writes.add(what);
    }

    @Override
    public void setWhitelistEnabled(boolean enabled) {
        wrote("whitelist " + enabled);
    }

    @Override
    public void reloadWhitelist() {
        wrote("reload whitelist");
    }

    @Override
    public void setDefaultGameMode(dev.brms.eris.bridge.GameModeKind mode) {
        wrote("mode " + mode);
    }

    @Override
    public void setMotd(String motd) {
        wrote("motd " + motd);
    }

    @Override
    public void setMaxPlayers(int players) {
        wrote("limit " + players);
    }

    @Override
    public void savePlayers() {
        wrote("save players");
    }

    @Override
    public dev.brms.eris.bridge.ServerHooks hooks() {
        return game.serverHooks;
    }

    /** Fires on the calling thread; a test that needs the real one calls it from another. */
    @Override
    public dev.brms.eris.bridge.HookPoint<dev.brms.eris.bridge.ServerPing> ping() {
        return game.serverPing;
    }

    @Override
    public int spawnProtectionRadius() {
        return spawnProtection;
    }

    volatile int spawnProtection = 16;
    volatile boolean allowNether = true;
    volatile int idleTimeout;

    @Override
    public boolean allowNether() {
        return allowNether;
    }

    @Override
    public int playerIdleTimeout() {
        return idleTimeout;
    }

    @Override
    public void setPlayerIdleTimeout(int minutes) {
        idleTimeout = minutes;
    }

    private final FakeBridge game;
    final List<BanEntry> ipBans = new ArrayList<>();
    final Map<UUID, ProfileBan> profileBans = new LinkedHashMap<>();
    volatile boolean onlineMode;
    Path worldContainer = Path.of("world-container");
    Path pluginsFolder = Path.of("plugins");
    TickStats stats = new TickStats(20.0, 19.5, 19.0, 12.5);
    boolean whitelist;
    final List<String> broadcasts = new ArrayList<>();

    FakeServerInfo(FakeBridge game) {
        this.game = game;
    }

    @Override
    public int maxPlayers() {
        return 20;
    }

    @Override
    public String motd() {
        return "\u00a7aAn Eris test server";
    }

    @Override
    public String ip() {
        return "";
    }

    @Override
    public int port() {
        return 25999;
    }

    @Override
    public Path worldContainer() {
        return worldContainer;
    }

    @Override
    public Path pluginsFolder() {
        return pluginsFolder;
    }

    @Override
    public TickStats tickStats() {
        return stats;
    }

    @Override
    public int broadcast(String legacyText) {
        return broadcast(legacyText, null);
    }

    @Override
    public int broadcast(String legacyText, String permission) {
        broadcasts.add(legacyText);
        int recipients = 0;
        for (PlayerBridge player : game.onlinePlayers()) {
            if (permission == null
                    || game.permissions.check(player.uuid(), permission).orElse(false)) {
                player.sendMessage(legacyText);
                recipients++;
            }
        }
        game.console.sendMessage(legacyText);
        return recipients + 1;
    }

    private static boolean current(BanEntry ban) {
        return ban.expires().map(Instant.now()::isBefore).orElse(true);
    }

    /** As the game: blank texts become its defaults. */
    private static BanEntry stored(String target, BanEntry ban) {
        return new BanEntry(
                target,
                ban.reason().isBlank() ? "Banned by an operator." : ban.reason(),
                ban.source().isBlank() ? "(Unknown)" : ban.source(),
                ban.created(),
                ban.expires());
    }

    @Override
    public List<ProfileBan> profileBans() {
        game.requireMain("ban list read");
        return profileBans.values().stream().filter(b -> current(b.entry())).toList();
    }

    @Override
    public void banProfile(ProfileBan ban) {
        game.requireMain("ban list write");
        profileBans.put(
                ban.uuid(), new ProfileBan(ban.uuid(), stored(ban.entry().target(), ban.entry())));
    }

    @Override
    public boolean pardonProfile(UUID uuid) {
        game.requireMain("ban list write");
        ProfileBan removed = profileBans.remove(uuid);
        return removed != null && current(removed.entry());
    }

    @Override
    public void banIp(BanEntry ban) {
        game.requireMain("IP ban list write");
        ipBans.removeIf(e -> e.target().equals(ban.target()));
        ipBans.add(stored(ban.target(), ban));
    }

    @Override
    public boolean pardonIp(String address) {
        game.requireMain("IP ban list write");
        return ipBans.removeIf(e -> e.target().equals(address));
    }

    boolean profileBanned(UUID uuid) {
        ProfileBan ban = profileBans.get(uuid);
        return ban != null && current(ban.entry());
    }

    @Override
    public List<BanEntry> bannedIps() {
        game.requireMain("ban list read");
        return ipBans.stream().filter(FakeServerInfo::current).toList();
    }

    @Override
    public boolean isIpBanned(String address) {
        game.requireMain("ban list read");
        // As the game's lookup: an expired ban that was not purged still counts.
        return ipBans.stream().anyMatch(e -> e.target().equals(address));
    }

    @Override
    public boolean onlineMode() {
        return onlineMode;
    }

    @Override
    public dev.brms.eris.bridge.GameModeKind defaultGameMode() {
        return dev.brms.eris.bridge.GameModeKind.SURVIVAL;
    }

    @Override
    public boolean pvpAllowed() {
        return true;
    }

    @Override
    public boolean whitelistEnforced() {
        return whitelist;
    }
}
