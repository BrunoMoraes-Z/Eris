// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BanEntry;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ServerInfoBridge;
import dev.brms.eris.bridge.TickStats;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Fixed server facts, with broadcasts delivered to the fake players and the console. */
final class FakeServerInfo implements ServerInfoBridge {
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
    final List<BanEntry> nameBans = new ArrayList<>();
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

    @Override
    public List<BanEntry> bannedNames() {
        return nameBans;
    }

    @Override
    public List<BanEntry> bannedIps() {
        game.requireMain("ban list read");
        return ipBans.stream()
                .filter(e -> e.expires().map(java.time.Instant.now()::isBefore).orElse(true))
                .toList();
    }

    @Override
    public boolean isIpBanned(String address) {
        game.requireMain("ban list read");
        // As the game's lookup: an expired ban that was not purged still counts.
        return ipBans.stream().anyMatch(e -> e.target().equals(address));
    }

    @Override
    public boolean onlineMode() {
        return false;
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
