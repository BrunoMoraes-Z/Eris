// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BanEntry;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ProfileBan;
import dev.brms.eris.bridge.ServerHooks;
import dev.brms.eris.bridge.ServerInfoBridge;
import dev.brms.eris.bridge.ServerPing;
import dev.brms.eris.bridge.TickStats;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.BanListEntry;
import net.minecraft.server.players.IpBanList;
import net.minecraft.server.players.IpBanListEntry;
import net.minecraft.server.players.UserBanList;
import net.minecraft.server.players.UserBanListEntry;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Server facts. Tick statistics come from the server's own tick durations ({@code
 * getTickTimesNanos}, the last 100 ticks, for {@code mspt}) and from {@link TickAverages} for the
 * 1, 5 and 15 minute rates; the averages start (and the per-tick listeners are registered) on the
 * first call to {@link #tickStats()}, so a plugin that never asks costs nothing per tick.
 */
final class McServerInfo implements ServerInfoBridge {
    @Override
    public boolean allowNether() {
        // Dedicated servers only (the property lives in server.properties); an integrated server
        // has no such switch, so the Nether is on.
        return !(server instanceof DedicatedServer dedicated)
                || dedicated.getProperties().allowNether;
    }

    @Override
    public int playerIdleTimeout() {
        return server.getPlayerIdleTimeout();
    }

    @Override
    public void setPlayerIdleTimeout(int minutes) {
        server.setPlayerIdleTimeout(minutes);
    }

    @Override
    public int spawnProtectionRadius() {
        return server.getSpawnProtectionRadius();
    }

    private final MinecraftServer server;
    private final McPermissions permissions;
    private final Object lock = new Object();
    private final Consumer<ServerTickEvent.Pre> preListener = e -> tickStart = System.nanoTime();
    private final Consumer<ServerTickEvent.Post> tickListener = this::onTick;
    private volatile long tickStart;
    private volatile TickAverages averages;

    private final McOfflinePlayers offlinePlayers;
    private final Consumer<String> requireMainThread;
    private final ErisServerHooks hooks;
    private final ErisPingHooks ping;

    McServerInfo(
            MinecraftServer server,
            McPermissions permissions,
            McOfflinePlayers offlinePlayers,
            Consumer<String> requireMainThread) {
        this.server = server;
        this.permissions = permissions;
        this.offlinePlayers = offlinePlayers;
        this.requireMainThread = requireMainThread;
        this.hooks = new ErisServerHooks(server, System.getLogger("eris"));
        this.ping = new ErisPingHooks(System.getLogger("eris"));
    }

    @Override
    public ServerHooks hooks() {
        return hooks;
    }

    @Override
    public HookPoint<ServerPing> ping() {
        return ping.ping();
    }

    void close() {
        hooks.close();
        ping.close();
        NeoForge.EVENT_BUS.unregister(preListener);
        NeoForge.EVENT_BUS.unregister(tickListener);
        averages = null;
    }

    @Override
    public int maxPlayers() {
        return server.getMaxPlayers();
    }

    @Override
    public String motd() {
        String motd = server.getMotd();
        return motd == null ? "" : motd;
    }

    @Override
    public String ip() {
        String ip = server.getLocalIp();
        return ip == null ? "" : ip;
    }

    @Override
    public int port() {
        return server.getPort();
    }

    @Override
    public Path worldContainer() {
        return server.getServerDirectory().toAbsolutePath().normalize();
    }

    @Override
    public Path pluginsFolder() {
        return worldContainer().resolve("plugins");
    }

    @Override
    public TickStats tickStats() {
        TickAverages current = averages;
        if (current == null) {
            synchronized (lock) {
                current = averages;
                if (current == null) {
                    current = new TickAverages(recentMillis());
                    averages = current;
                    NeoForge.EVENT_BUS.addListener(preListener);
                    NeoForge.EVENT_BUS.addListener(tickListener);
                }
            }
        }
        return current.stats(recentMillis());
    }

    private void onTick(ServerTickEvent.Post event) {
        TickAverages current = averages;
        long start = tickStart;
        if (current != null && start != 0) {
            // The duration of this tick alone (Pre to Post), not the 100-tick mean: feeding a mean
            // into an exponential average would smooth twice.
            long nanos = System.nanoTime() - start;
            current.record(nanos / 1_000_000.0, server.tickRateManager().tickrate());
        }
    }

    /** Mean of the last 100 recorded tick durations in milliseconds, 0 before the first tick. */
    private double recentMillis() {
        long total = 0;
        int count = 0;
        for (long nanos : server.getTickTimesNanos()) {
            if (nanos > 0) {
                total += nanos;
                count++;
            }
        }
        return count == 0 ? 0 : total / (double) count / 1_000_000.0;
    }

    @Override
    public int broadcast(String legacyText) {
        Component message = Texts.legacy(legacyText);
        // PlayerList.broadcastSystemMessage also logs to the console
        // (MinecraftServer.sendSystemMessage).
        server.getPlayerList().broadcastSystemMessage(message, false);
        // Bukkit counts the console among the recipients.
        return server.getPlayerList().getPlayerCount() + 1;
    }

    @Override
    public int broadcast(String legacyText, String permission) {
        Component message = Texts.legacy(legacyText);
        int recipients = 1;
        server.sendSystemMessage(message);
        for (ServerPlayer player : new ArrayList<>(server.getPlayerList().getPlayers())) {
            UUID uuid = player.getUUID();
            if (permissions.check(uuid, permission).orElse(false)) {
                player.sendSystemMessage(message);
                recipients++;
            }
        }
        return recipients;
    }

    @Override
    public List<BanEntry> bannedIps() {
        List<BanEntry> result = new ArrayList<>();
        for (IpBanListEntry entry : server.getPlayerList().getIpBans().getEntries()) {
            if (entry.getUser() != null && !expired(entry)) {
                result.add(convert(entry, entry.getUser()));
            }
        }
        return result;
    }

    @Override
    public List<ProfileBan> profileBans() {
        requireMainThread.accept("ban list read");
        List<ProfileBan> result = new ArrayList<>();
        for (UserBanListEntry entry : server.getPlayerList().getBans().getEntries()) {
            GameProfile user = entry.getUser();
            if (user != null && !expired(entry)) {
                result.add(new ProfileBan(user.getId(), convert(entry, user.getName())));
            }
        }
        return result;
    }

    // The game's add and remove save the file and log an IOException themselves (ADR-054).

    @Override
    public void banProfile(ProfileBan ban) {
        requireMainThread.accept("ban list write");
        BanEntry entry = ban.entry();
        String name =
                entry.target().isEmpty()
                        ? offlinePlayers.nameOf(ban.uuid()).orElse("")
                        : entry.target();
        GameProfile profile = new GameProfile(ban.uuid(), name);
        UserBanListEntry added =
                new UserBanListEntry(
                        profile,
                        Date.from(entry.created()),
                        defaulted(entry.source()),
                        expiry(entry),
                        defaulted(entry.reason()));
        UserBanList bans = server.getPlayerList().getBans();
        bans.add(added);
        if (expired(added)) {
            // As on Paper, a ban that already ended does not stay in the file.
            bans.remove(profile);
        }
    }

    @Override
    public boolean pardonProfile(UUID uuid) {
        requireMainThread.accept("ban list write");
        UserBanList bans = server.getPlayerList().getBans();
        GameProfile profile = new GameProfile(uuid, "");
        boolean banned = bans.get(profile) != null; // get drops the expired entries first
        bans.remove(profile);
        return banned;
    }

    @Override
    public void banIp(BanEntry ban) {
        requireMainThread.accept("IP ban list write");
        IpBanListEntry added =
                new IpBanListEntry(
                        ban.target(),
                        Date.from(ban.created()),
                        defaulted(ban.source()),
                        expiry(ban),
                        defaulted(ban.reason()));
        IpBanList bans = server.getPlayerList().getIpBans();
        bans.add(added);
        if (expired(added)) {
            bans.remove(ban.target());
        }
    }

    @Override
    public boolean pardonIp(String address) {
        requireMainThread.accept("IP ban list write");
        IpBanList bans = server.getPlayerList().getIpBans();
        boolean banned = bans.get(address) != null;
        bans.remove(address);
        return banned;
    }

    /** A blank text becomes null, for which the game's entry has its own default. */
    private static String defaulted(String text) {
        return text.isBlank() ? null : text;
    }

    private static Date expiry(BanEntry entry) {
        return entry.expires().map(Date::from).orElse(null);
    }

    @Override
    public boolean isIpBanned(String address) {
        // Not isBanned: that one still counts an expired entry. get drops those first.
        return server.getPlayerList().getIpBans().get(address) != null;
    }

    @Override
    public boolean whitelistEnforced() {
        return server.getPlayerList().isUsingWhitelist();
    }

    @Override
    public boolean onlineMode() {
        return server.usesAuthentication();
    }

    @Override
    public dev.brms.eris.bridge.GameModeKind defaultGameMode() {
        return switch (server.getDefaultGameType()) {
            case CREATIVE -> dev.brms.eris.bridge.GameModeKind.CREATIVE;
            case ADVENTURE -> dev.brms.eris.bridge.GameModeKind.ADVENTURE;
            case SPECTATOR -> dev.brms.eris.bridge.GameModeKind.SPECTATOR;
            default -> dev.brms.eris.bridge.GameModeKind.SURVIVAL;
        };
    }

    @Override
    public boolean pvpAllowed() {
        return server.isPvpAllowed();
    }

    private static boolean expired(BanListEntry<?> entry) {
        Date expires = entry.getExpires();
        return expires != null && expires.before(new Date());
    }

    private static BanEntry convert(BanListEntry<?> entry, String target) {
        Date expires = entry.getExpires();
        return new BanEntry(
                target == null ? "" : target,
                entry.getReason(),
                entry.getSource(),
                entry.getCreated().toInstant(),
                expires == null
                        ? Optional.empty()
                        : Optional.of(Instant.ofEpochMilli(expires.getTime())));
    }
}
