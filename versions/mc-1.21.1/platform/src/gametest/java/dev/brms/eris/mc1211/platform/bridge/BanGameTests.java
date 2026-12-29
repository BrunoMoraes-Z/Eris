// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.GameProfileRepository;
import com.mojang.authlib.yggdrasil.ProfileNotFoundException;
import dev.brms.eris.bridge.BanEntry;
import dev.brms.eris.bridge.OfflinePlayerBridge;
import dev.brms.eris.bridge.ProfileBan;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ServerInfoBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.configuration.ServerboundFinishConfigurationPacket;
import net.minecraft.network.protocol.login.ClientboundGameProfilePacket;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.server.players.IpBanListEntry;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Bans written by plugins (ADR-054, platform side). Every test runs in one tick and in its own
 * batch, and removes what it added: the ban lists are server-wide.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BanGameTests {

    /** The address of every embedded connection, as the game's IP list reads it. */
    private static final String EMBEDDED_IP = "embedded";

    private BanGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ErisGameBridge bridge() {
        return PluginService.bridge();
    }

    private static Instant seconds() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS);
    }

    private static BanEntry entry(String target, String reason, String source, Instant expires) {
        return new BanEntry(target, reason, source, seconds(), Optional.ofNullable(expires));
    }

    private static Optional<ProfileBan> listed(UUID uuid) {
        return bridge().serverInfo().profileBans().stream()
                .filter(ban -> ban.uuid().equals(uuid))
                .findFirst();
    }

    /** The object of the saved list whose {@code key} is {@code value}. */
    private static Optional<JsonObject> saved(Path file, String key, String value) {
        try {
            JsonArray array = JsonParser.parseString(Files.readString(file)).getAsJsonArray();
            for (JsonElement element : array) {
                if (element.getAsJsonObject().get(key).getAsString().equals(value)) {
                    return Optional.of(element.getAsJsonObject());
                }
            }
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean has(JsonObject object, String key, String value) {
        return object.has(key) && object.get(key).getAsString().equals(value);
    }

    @GameTest(template = "empty", batch = "eris_bans_write")
    public static void banReplaceAndPardonAreSaved(GameTestHelper helper) {
        ServerInfoBridge info = bridge().serverInfo();
        PlayerList list = server(helper).getPlayerList();
        Path users = list.getBans().getFile().toPath();
        Path ips = list.getIpBans().getFile().toPath();
        UUID uuid = UUID.randomUUID();
        String id = uuid.toString();
        String ip = "203.0.113.52";
        try {
            info.banProfile(new ProfileBan(uuid, entry("BanWrite", "first", "tester", null)));
            JsonObject first = saved(users, "uuid", id).orElseThrow();
            require(
                    helper,
                    has(first, "name", "BanWrite")
                            && has(first, "reason", "first")
                            && has(first, "source", "tester")
                            && has(first, "expires", "forever"),
                    "saved ban: " + first);
            require(
                    helper,
                    bridge().offlinePlayers().byUuid(uuid).isBanned(),
                    "isBanned does not see the ban");

            Instant end = seconds().plus(Duration.ofDays(1));
            // An empty name is filled from what the server knows, here the entry being replaced.
            info.banProfile(new ProfileBan(uuid, entry("", " ", "", end)));
            BanEntry replaced = listed(uuid).orElseThrow().entry();
            require(
                    helper,
                    replaced.target().equals("BanWrite")
                            && replaced.reason().equals("Banned by an operator.")
                            && replaced.source().equals("(Unknown)")
                            && replaced.expires().equals(Optional.of(end)),
                    "replaced ban: " + replaced);
            require(
                    helper,
                    info.profileBans().stream().filter(b -> b.uuid().equals(uuid)).count() == 1,
                    "the ban was not replaced");
            require(
                    helper,
                    has(saved(users, "uuid", id).orElseThrow(), "reason", "Banned by an operator."),
                    "the replacement was not saved");

            require(helper, info.pardonProfile(uuid), "pardon found no ban");
            require(helper, listed(uuid).isEmpty(), "still listed after the pardon");
            require(helper, saved(users, "uuid", id).isEmpty(), "still saved after the pardon");
            require(helper, !info.pardonProfile(uuid), "pardon of nobody answered true");

            info.banIp(entry(ip, "", "", null));
            JsonObject savedIp = saved(ips, "ip", ip).orElseThrow();
            require(
                    helper,
                    has(savedIp, "reason", "Banned by an operator.")
                            && has(savedIp, "source", "(Unknown)")
                            && has(savedIp, "expires", "forever"),
                    "saved IP ban: " + savedIp);
            info.banIp(entry(ip, "again", "tester", null));
            require(
                    helper,
                    has(saved(ips, "ip", ip).orElseThrow(), "reason", "again")
                            && info.bannedIps().stream().filter(b -> b.target().equals(ip)).count()
                                    == 1,
                    "the IP ban was not replaced");
            require(helper, info.pardonIp(ip), "pardonIp found no ban");
            require(helper, saved(ips, "ip", ip).isEmpty(), "IP ban still saved");
            require(helper, !info.pardonIp(ip), "pardonIp of nothing answered true");
        } finally {
            list.getBans().remove(new GameProfile(uuid, ""));
            list.getIpBans().remove(ip);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_bans_expired")
    public static void anExpiredBanIsNeitherListedNorInForce(GameTestHelper helper) {
        ServerInfoBridge info = bridge().serverInfo();
        PlayerList list = server(helper).getPlayerList();
        UUID written = UUID.randomUUID();
        UUID left = UUID.randomUUID();
        String ip = "203.0.113.53";
        Instant past = seconds().minusSeconds(60);
        try {
            info.banProfile(new ProfileBan(written, entry("BanPast", "r", "s", past)));
            info.banIp(entry(ip, "r", "s", past));
            require(helper, listed(written).isEmpty(), "an ended ban is listed");
            require(
                    helper,
                    saved(list.getBans().getFile().toPath(), "uuid", written.toString()).isEmpty(),
                    "an ended ban stayed in the file");
            require(
                    helper,
                    saved(list.getIpBans().getFile().toPath(), "ip", ip).isEmpty(),
                    "an ended IP ban stayed in the file");
            require(helper, !info.pardonIp(ip), "pardon counted an ended IP ban");

            // One that ended while it was in the list, as a temporary ban does.
            list.getBans()
                    .add(
                            new UserBanListEntry(
                                    new GameProfile(left, "BanEnded"),
                                    null,
                                    null,
                                    java.util.Date.from(past),
                                    null));
            require(helper, listed(left).isEmpty(), "an expired entry is listed");
            require(
                    helper,
                    !bridge().offlinePlayers().byUuid(left).isBanned(),
                    "isBanned counts an expired entry");
            require(helper, !info.pardonProfile(left), "pardon counted an expired entry");
        } finally {
            list.getBans().remove(new GameProfile(written, ""));
            list.getBans().remove(new GameProfile(left, ""));
            list.getIpBans().remove(ip);
        }
        helper.succeed();
    }

    /**
     * One list for the plugins and the commands. The commands take a selector: the GameTest server
     * has no profile cache to resolve a name with.
     */
    @GameTest(template = "empty", batch = "eris_bans_commands")
    public static void gameCommandsAndPluginsShareTheList(GameTestHelper helper) {
        ServerPlayer player = join(helper, "BanCommand");
        player.addTag("eris-ban-command");
        ServerInfoBridge info = bridge().serverInfo();
        MinecraftServer server = server(helper);
        UUID uuid = player.getUUID();
        try {
            info.banProfile(new ProfileBan(uuid, entry("BanCommand", "plugin", "p", null)));
            require(helper, player.connection.getConnection().isConnected(), "banProfile kicked");
            server.getCommands()
                    .performPrefixedCommand(
                            server.createCommandSourceStack(), "pardon @a[tag=eris-ban-command]");
            require(helper, listed(uuid).isEmpty(), "/pardon did not lift the plugin's ban");

            server.getCommands()
                    .performPrefixedCommand(
                            server.createCommandSourceStack(),
                            "ban @a[tag=eris-ban-command] by command");
            BanEntry ban = listed(uuid).orElseThrow().entry();
            require(
                    helper,
                    ban.target().equals("BanCommand") && ban.reason().equals("by command"),
                    "profileBans() does not show the /ban: " + ban);
        } finally {
            server.getPlayerList().getBans().remove(player.getGameProfile());
            if (server.getPlayerList().getPlayer(uuid) == player) {
                server.getPlayerList().remove(player);
            }
        }
        helper.succeed();
    }

    /**
     * The first packet that decides a login. With plugins the pre-login hook may run on its own
     * thread, so the listener is ticked until it answers.
     */
    private static String loginOutcome(GameTestHelper helper, String name) {
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        ServerLoginPacketListenerImpl listener =
                new ServerLoginPacketListenerImpl(server(helper), connection, false);
        listener.handleHello(
                new ServerboundHelloPacket(name, UUIDUtil.createOfflinePlayerUUID(name)));
        for (int attempt = 0; attempt < 500; attempt++) {
            listener.tick();
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof ClientboundLoginDisconnectPacket disconnect) {
                    return disconnect.getReason().getString();
                }
                if (packet instanceof ClientboundGameProfilePacket) {
                    return "accepted";
                }
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return "nothing sent";
    }

    /** The server admits one player, so a free slot depends on who else is online. */
    private static boolean admitted(String outcome) {
        return outcome.equals("accepted")
                || outcome.equals(
                        Component.translatable("multiplayer.disconnect.server_full").getString());
    }

    @GameTest(template = "empty", batch = "eris_bans_login")
    public static void theFirstLoginAfterABanEndedSucceeds(GameTestHelper helper) {
        require(helper, !server(helper).usesAuthentication(), "the test server must run offline");
        PlayerList list = server(helper).getPlayerList();
        GameProfile profile =
                new GameProfile(UUIDUtil.createOfflinePlayerUUID("BanLogin"), "BanLogin");
        java.util.Date past = java.util.Date.from(seconds().minusSeconds(60));
        java.util.Date future = java.util.Date.from(seconds().plus(Duration.ofDays(1)));
        try {
            list.getBans().add(new UserBanListEntry(profile, null, null, past, "over"));
            String outcome = loginOutcome(helper, "BanLogin");
            require(helper, admitted(outcome), "after an ended profile ban: " + outcome);

            list.getIpBans().add(new IpBanListEntry(EMBEDDED_IP, null, null, past, "over"));
            outcome = loginOutcome(helper, "BanLogin");
            require(helper, admitted(outcome), "after an ended IP ban: " + outcome);

            list.getBans().add(new UserBanListEntry(profile, null, null, future, "still banned"));
            String kick = configurationKick(helper, profile);
            require(
                    helper,
                    kick.contains("still banned") && kick.contains(day(future)),
                    "an unexpired profile ban: " + kick);
            list.getBans().remove(profile);

            list.getIpBans()
                    .add(new IpBanListEntry(EMBEDDED_IP, null, null, future, "address banned"));
            kick = configurationKick(helper, profile);
            require(
                    helper,
                    kick.contains("address banned") && kick.contains(day(future)),
                    "an unexpired IP ban: " + kick);
            list.getIpBans().remove(EMBEDDED_IP);

            // Without plugins the hook exits early and the game keeps its own behaviour.
            list.getBans().add(new UserBanListEntry(profile, null, null, past, "over"));
            PlatformHooks.LOGIN.setActive(false);
            try {
                String untouched;
                try {
                    untouched = loginOutcome(helper, "BanLogin");
                } catch (NullPointerException gameFault) {
                    untouched = "NullPointerException";
                }
                require(
                        helper,
                        untouched.equals("NullPointerException"),
                        "without plugins the game behaved differently: " + untouched);
            } finally {
                PlatformHooks.LOGIN.setActive(true);
            }
        } finally {
            list.getBans().remove(profile);
            list.getIpBans().remove(EMBEDDED_IP);
        }
        helper.succeed();
    }

    /**
     * The check that ends the configuration phase. The whitelist refuses the joiner after the
     * profile ban check, so nobody has to be placed in the world.
     */
    @GameTest(template = "empty", batch = "eris_bans_configuration")
    public static void anEndedBanDoesNotBreakTheConfigurationPhase(GameTestHelper helper) {
        PlayerList list = server(helper).getPlayerList();
        GameProfile profile = new GameProfile(UUID.randomUUID(), "BanConfig");
        java.util.Date past = java.util.Date.from(seconds().minusSeconds(60));
        boolean whitelist = list.isUsingWhitelist();
        try {
            list.getBans().add(new UserBanListEntry(profile, null, null, past, "over"));
            list.getIpBans().add(new IpBanListEntry(EMBEDDED_IP, null, null, past, "over"));
            list.setUsingWhiteList(true);
            String kick = configurationKick(helper, profile);
            String notListed =
                    Component.translatable("multiplayer.disconnect.not_whitelisted").getString();
            require(helper, kick.equals(notListed), "kicked with: " + kick);
            require(
                    helper,
                    list.getIpBans().getEntries().stream()
                            .noneMatch(e -> EMBEDDED_IP.equals(e.getDisplayName().getString())),
                    "the ended IP ban was not removed");
        } finally {
            list.setUsingWhiteList(whitelist);
            list.getBans().remove(profile);
            list.getIpBans().remove(EMBEDDED_IP);
        }
        helper.succeed();
    }

    private static String day(java.util.Date date) {
        return new java.text.SimpleDateFormat("yyyy-MM-dd").format(date);
    }

    /**
     * What the check that ends the configuration phase disconnects the profile with, or nothing.
     * Only for a profile that check refuses: an admitted one would be placed in the world.
     */
    private static String configurationKick(GameTestHelper helper, GameProfile profile) {
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        ServerConfigurationPacketListenerImpl listener =
                new ServerConfigurationPacketListenerImpl(
                        server(helper),
                        connection,
                        CommonListenerCookie.createInitial(profile, false));
        listener.returnToWorld();
        listener.handleConfigurationFinished(ServerboundFinishConfigurationPacket.INSTANCE);
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundDisconnectPacket kick) {
                return kick.reason().getString();
            }
        }
        return "";
    }

    private static ServerPlayer join(GameTestHelper helper, String name) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    @GameTest(template = "empty", batch = "eris_bans_owner")
    public static void currentOwnerAnswersOnlyWithProof(GameTestHelper helper) throws IOException {
        MinecraftServer server = server(helper);
        PlayerList list = server.getPlayerList();
        Path dir = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        Files.createDirectories(dir);
        Map<UUID, GameProfile> cache = new HashMap<>();
        McOfflinePlayers directory =
                new McOfflinePlayers(
                        server,
                        PermissionService.of(server, new Silent()),
                        BanGameTests::bridge,
                        uuid -> Optional.ofNullable(cache.get(uuid)),
                        () -> false,
                        Duration.ZERO);
        McOfflinePlayers proxied =
                new McOfflinePlayers(
                        server,
                        PermissionService.of(server, new Silent()),
                        BanGameTests::bridge,
                        uuid -> Optional.ofNullable(cache.get(uuid)),
                        () -> true,
                        Duration.ZERO);
        McOfflinePlayers keeping =
                new McOfflinePlayers(
                        server,
                        PermissionService.of(server, new Silent()),
                        BanGameTests::bridge,
                        uuid -> Optional.ofNullable(cache.get(uuid)),
                        () -> false,
                        Duration.ofHours(1));
        Path toml = Files.createTempFile("eris-proxy", ".toml");
        List<Path> files = new ArrayList<>();
        List<GameProfile> bans = new ArrayList<>();
        ServerPlayer online = join(helper, "BanOwnerOn");
        try {
            require(
                    helper,
                    bridge().profiles()
                            .currentOwner("banowneron")
                            .map(ProfileData::uuid)
                            .equals(Optional.of(online.getUUID())),
                    "the online player");

            UUID recent = UUID.randomUUID();
            cache.put(recent, new GameProfile(recent, "BanRecent"));
            files.add(dataFile(dir, recent, Duration.ofDays(29)));
            require(helper, owner(directory, "banrecent", recent, "BanRecent"), "a recent player");

            UUID old = UUID.randomUUID();
            cache.put(old, new GameProfile(old, "BanOld"));
            files.add(dataFile(dir, old, Duration.ofDays(31)));
            require(helper, directory.currentOwner("BanOld").isEmpty(), "an old player");

            // A was banned as BanStale and has been renamed since.
            UUID renamed = UUID.randomUUID();
            GameProfile stale = new GameProfile(renamed, "BanStale");
            list.getBans().add(new UserBanListEntry(stale));
            bans.add(stale);
            cache.put(renamed, new GameProfile(renamed, "BanRenamed"));
            files.add(dataFile(dir, renamed, Duration.ZERO));
            require(helper, directory.currentOwner("BanStale").isEmpty(), "a stale list name");
            require(helper, directory.byName("BanStale").isEmpty(), "a stale name found");
            require(helper, keeping.currentOwner("BanStale").isEmpty(), "before the new holder");

            UUID holder = UUID.randomUUID();
            cache.put(holder, new GameProfile(holder, "BanStale"));
            files.add(dataFile(dir, holder, Duration.ZERO));
            require(
                    helper,
                    owner(directory, "BanStale", holder, "BanStale"),
                    "the holder, despite the stale entry of a renamed player");
            require(
                    helper,
                    directory
                            .byName("banstale")
                            .map(OfflinePlayerBridge::uuid)
                            .equals(Optional.of(holder)),
                    "the holder by name");
            require(helper, keeping.byName("BanStale").isEmpty(), "the listing is reused");

            UUID second = UUID.randomUUID();
            cache.put(second, new GameProfile(second, "BanStale"));
            files.add(dataFile(dir, second, Duration.ZERO));
            require(helper, directory.currentOwner("BanStale").isEmpty(), "two holders");

            for (String spelling : List.of("BanOffline", "banOFFLINE")) {
                UUID uuid = UUIDUtil.createOfflinePlayerUUID(spelling);
                GameProfile profile = new GameProfile(uuid, spelling);
                list.getBans().add(new UserBanListEntry(profile));
                bans.add(profile);
                if (spelling.equals("BanOffline")) {
                    require(
                            helper,
                            owner(directory, "BANOFFLINE", uuid, spelling),
                            "an offline UUID in another case");
                }
            }
            require(
                    helper,
                    owner(
                            directory,
                            "BanOffline",
                            UUIDUtil.createOfflinePlayerUUID("BanOffline"),
                            "BanOffline"),
                    "the exact spelling among two");
            require(
                    helper,
                    directory.currentOwner("BANOFFLINE").isEmpty(),
                    "two spellings and neither is exact");
            require(helper, directory.currentOwner("BanNobody").isEmpty(), "an unknown name");

            // A login plugin's UUID beside the old offline one: neither is proven.
            for (UUID uuid :
                    List.of(UUIDUtil.createOfflinePlayerUUID("BanMixed"), UUID.randomUUID())) {
                GameProfile profile = new GameProfile(uuid, "BanMixed");
                list.getBans().add(new UserBanListEntry(profile));
                bans.add(profile);
            }
            require(
                    helper,
                    directory.currentOwner("BanMixed").isEmpty(),
                    "an offline UUID beside another one");

            // Behind a proxy with Mojang identities a leftover offline UUID proves nothing.
            UUID leftover = UUIDUtil.createOfflinePlayerUUID("BanLeftover");
            GameProfile gone = new GameProfile(leftover, "BanLeftover");
            list.getBans().add(new UserBanListEntry(gone));
            bans.add(gone);
            require(
                    helper,
                    owner(directory, "BanLeftover", leftover, "BanLeftover"),
                    "a leftover offline UUID without a proxy");
            require(
                    helper,
                    proxied.currentOwner("BanLeftover").isEmpty(),
                    "a leftover offline UUID behind a proxy");
            // Offline-mode BungeeCord forwards offline UUIDs: the recent player is still proof.
            UUID bungee = UUIDUtil.createOfflinePlayerUUID("BanBungee");
            cache.put(bungee, new GameProfile(bungee, "BanBungee"));
            files.add(dataFile(dir, bungee, Duration.ZERO));
            require(
                    helper,
                    owner(proxied, "banbungee", bungee, "BanBungee"),
                    "a recent offline UUID behind a proxy");

            require(helper, !McOfflinePlayers.mojangProxy(toml), "no proxy flag");
            Files.writeString(toml, "[proxy]\nbungeecord = true\n");
            require(helper, McOfflinePlayers.mojangProxy(toml), "bungeecord");
            Files.writeString(toml, "[proxy.velocity]\nenabled = true\n");
            require(helper, McOfflinePlayers.mojangProxy(toml), "velocity");
            Files.writeString(toml, "[proxy.velocity]\nenabled = true\nonline-mode = false\n");
            require(helper, !McOfflinePlayers.mojangProxy(toml), "velocity in offline mode");
        } finally {
            directory.close();
            proxied.close();
            keeping.close();
            Files.deleteIfExists(toml);
            bans.forEach(list.getBans()::remove);
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
            list.remove(online);
        }
        helper.succeed();
    }

    private static boolean owner(McOfflinePlayers directory, String asked, UUID uuid, String name) {
        return directory
                .currentOwner(asked)
                .filter(found -> found.getId().equals(uuid) && found.getName().equals(name))
                .isPresent();
    }

    private static Path dataFile(Path dir, UUID uuid, Duration age) throws IOException {
        Path file = Files.createFile(dir.resolve(uuid + ".dat"));
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(age)));
        return file;
    }

    /** The permission service is the server's own by now; this logger is never used. */
    private static final class Silent implements System.Logger {
        @Override
        public String getName() {
            return "eris-test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return false;
        }

        @Override
        public void log(
                Level level, java.util.ResourceBundle bundle, String message, Throwable thrown) {}

        @Override
        public void log(
                Level level,
                java.util.ResourceBundle bundle,
                String format,
                Object... parameters) {}
    }

    @GameTest(template = "empty", batch = "eris_bans_thread")
    public static void mainThreadMethodsThrowOffTheThread(GameTestHelper helper) {
        ServerInfoBridge info = bridge().serverInfo();
        UUID uuid = UUID.randomUUID();
        BanEntry ban = entry("203.0.113.54", "r", "s", null);
        Map<String, Runnable> calls = new HashMap<>();
        calls.put("profileBans", info::profileBans);
        calls.put("banProfile", () -> info.banProfile(new ProfileBan(uuid, ban)));
        calls.put("pardonProfile", () -> info.pardonProfile(uuid));
        calls.put("banIp", () -> info.banIp(ban));
        calls.put("pardonIp", () -> info.pardonIp(ban.target()));
        calls.put("currentOwner", () -> bridge().profiles().currentOwner("BanThread"));
        calls.forEach((name, call) -> {
            AtomicReference<Throwable> thrown = new AtomicReference<>();
            Thread thread =
                    new Thread(() -> {
                        try {
                            call.run();
                        } catch (Throwable t) {
                            thrown.set(t);
                        }
                    });
            thread.start();
            try {
                thread.join(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            require(
                    helper,
                    thrown.get() instanceof IllegalStateException
                            && thrown.get().getMessage().startsWith("Asynchronous "),
                    name + " off the thread: " + thrown.get());
        });
        require(helper, listed(uuid).isEmpty(), "a ban was written off the thread");
        require(helper, !info.isIpBanned(ban.target()), "an IP was banned off the thread");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_bans_lookup", timeoutTicks = 2000)
    public static void lookupTellsNoAccountFromNoAnswer(GameTestHelper helper) {
        UUID uuid = UUID.randomUUID();
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<Thread> askedOn = new AtomicReference<>();
        GameProfileRepository repository =
                (names, callback) -> {
                    requests.incrementAndGet();
                    askedOn.set(Thread.currentThread());
                    switch (names[0]) {
                        case "found" ->
                                callback.onProfileLookupSucceeded(new GameProfile(uuid, "Found"));
                        case "missing" ->
                                callback.onProfileLookupFailed(
                                        names[0], new ProfileNotFoundException("none"));
                        case "broken" ->
                                callback.onProfileLookupFailed(names[0], new IOException("down"));
                        default -> {}
                    }
                };
        McProfiles profiles =
                new McProfiles(
                        server(helper),
                        null,
                        repository,
                        operation -> {},
                        new ErisProfileHooks(System.getLogger("eris-test")));
        CompletableFuture<Optional<ProfileData>> found = profiles.lookup("found");
        CompletableFuture<Optional<ProfileData>> missing = profiles.lookup("missing");
        CompletableFuture<Optional<ProfileData>> broken = profiles.lookup("broken");
        CompletableFuture<Optional<ProfileData>> silent = profiles.lookup("silent");
        for (String invalid : List.of("", "has space", "seventeen_letters")) {
            CompletableFuture<Optional<ProfileData>> answer = profiles.lookup(invalid);
            require(
                    helper,
                    answer.isDone() && answer.join().isEmpty(),
                    "an invalid name: " + invalid);
        }
        Thread serverThread = Thread.currentThread();
        helper.succeedWhen(() -> {
            helper.assertTrue(
                    found.isDone() && missing.isDone() && broken.isDone() && silent.isDone(),
                    "waiting for the lookups");
            require(
                    helper,
                    found.join().equals(Optional.of(new ProfileData(uuid, "Found", List.of()))),
                    "found: " + found.join());
            require(helper, missing.join().isEmpty(), "no account: " + missing.join());
            require(helper, broken.isCompletedExceptionally(), "a failure looked like an answer");
            require(helper, silent.isCompletedExceptionally(), "silence looked like an answer");
            require(helper, requests.get() == 4, "requests: " + requests.get());
            require(helper, askedOn.get() != serverThread, "the lookup ran on the server thread");
        });
    }
}
