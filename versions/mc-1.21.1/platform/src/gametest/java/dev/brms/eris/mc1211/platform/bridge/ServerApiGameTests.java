// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.DataPackInfo;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.ServerInfoBridge;
import dev.brms.eris.bridge.ServerSettings;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.WhitelistToggle;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The server members of ADR-072 (piece C2). The state they change is server-wide, so the writes run
 * in one tick each, in a batch of their own, and restore what they found. The GameTest server is
 * not a dedicated server: what only {@code server.properties} holds is compared with Paper by the
 * system test.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ServerApiGameTests {

    private ServerApiGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ServerInfoBridge info() {
        return PluginService.bridge().serverInfo();
    }

    @GameTest(template = "empty")
    public static void settingsAnswerWhatTheGameRunsWith(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerSettings settings = info().settings();
        require(
                helper,
                settings.viewDistance() == server.getPlayerList().getViewDistance()
                        && settings.simulationDistance()
                                == server.getPlayerList().getSimulationDistance(),
                "distances " + settings);
        require(
                helper,
                settings.generateStructures()
                        == server.getWorldData().worldGenOptions().generateStructures(),
                "structures " + settings);
        require(
                helper,
                settings.allowFlight() == server.isFlightAllowed()
                        && settings.hardcore() == server.isHardcore()
                        && settings.logIps() == server.logIPs(),
                "flags " + settings);
        require(
                helper,
                settings.worldType().equals(ServerSettings.DEFAULTS.worldType())
                        && settings.enabledPacks().equals(List.of("vanilla"))
                        && settings.resourcePack().isEmpty(),
                "file facts without a server.properties " + settings);
        long[] times = info().tickTimes();
        require(helper, times.length == server.getTickTimesNanos().length, "" + times.length);
        long first = server.getTickTimesNanos()[0];
        times[0] = first + 1;
        require(helper, server.getTickTimesNanos()[0] == first, "tick times are not a copy");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void dataPacksListTheGamesOwnWithoutHiddenOnes(GameTestHelper helper) {
        var repository = server(helper).getPackRepository();
        List<DataPackInfo> packs = info().dataPacks();
        DataPackInfo vanilla =
                packs.stream().filter(p -> p.name().equals("vanilla")).findFirst().orElse(null);
        require(
                helper,
                vanilla != null
                        && vanilla.enabled()
                        && vanilla.compatibility().equals("COMPATIBLE"),
                "vanilla " + vanilla);
        require(helper, vanilla.titleJson().contains("dataPack.vanilla"), vanilla.titleJson());
        List<String> enabled =
                packs.stream().filter(DataPackInfo::enabled).map(DataPackInfo::name).toList();
        require(
                helper,
                enabled.equals(List.copyOf(repository.getSelectedIds())),
                enabled + " against " + repository.getSelectedIds());
        require(
                helper,
                packs.stream().noneMatch(p -> repository.getPack(p.name()).isHidden()),
                "a hidden pack is listed: " + packs);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_server_writes")
    public static void writesReachTheGame(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        PlayerList list = server.getPlayerList();
        String motd = server.getMotd();
        int max = list.getMaxPlayers();
        GameType mode = server.getDefaultGameType();
        boolean kicks = server.isEnforceWhitelist();
        try {
            info().setMotd("\u00a7aHello");
            require(helper, server.getMotd().equals("\u00a7aHello"), server.getMotd());
            info().setDefaultGameMode(GameModeKind.ADVENTURE);
            require(
                    helper,
                    server.getDefaultGameType() == GameType.ADVENTURE,
                    "" + server.getDefaultGameType());
            info().setKicksUnlisted(!kicks);
            require(helper, info().kicksUnlisted() != kicks, "enforce-whitelist");
            info().reloadWhitelist();
            GameProfile joining = new GameProfile(UUID.randomUUID(), "LimitProbe");
            InetSocketAddress from = new InetSocketAddress("127.0.0.1", 1234);
            info().setMaxPlayers(0);
            require(helper, list.getMaxPlayers() == 0, "limit " + list.getMaxPlayers());
            require(helper, list.canPlayerLogin(from, joining) != null, "the limit does not hold");
            info().setMaxPlayers(list.getPlayerCount() + 1);
            require(helper, list.canPlayerLogin(from, joining) == null, "the limit was not raised");
        } finally {
            info().setMaxPlayers(max);
            info().setKicksUnlisted(kicks);
            info().setMotd(motd);
            server.setDefaultGameType(mode);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_server_whitelist")
    public static void switchingTheWhitelistAsksOnce(GameTestHelper helper) {
        PlayerList list = server(helper).getPlayerList();
        boolean before = list.isUsingWhitelist();
        List<WhitelistToggle> heard = new ArrayList<>();
        Subscription subscription = info().hooks().whitelistToggle().subscribe(heard::add);
        try {
            info().setWhitelistEnabled(!before);
            require(helper, list.isUsingWhitelist() != before, "not switched");
        } finally {
            subscription.unsubscribe();
            list.setUsingWhiteList(before);
        }
        require(helper, heard.equals(List.of(new WhitelistToggle(!before))), "heard " + heard);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_server_save")
    public static void savePlayersWritesTheFilesOfThoseOnline(GameTestHelper helper)
            throws Exception {
        MinecraftServer server = server(helper);
        ServerPlayer player = join(server, "SaveProbe");
        Path file =
                server.getWorldPath(LevelResource.PLAYER_DATA_DIR)
                        .resolve(player.getStringUUID() + ".dat");
        try {
            Files.deleteIfExists(file);
            info().savePlayers();
            require(helper, Files.exists(file), "no file " + file);
        } finally {
            server.getPlayerList().remove(player);
            Files.deleteIfExists(file);
        }
        helper.succeed();
    }

    /**
     * {@code stop} from another thread clears the running flag, which the server reads after the
     * tick; the test sets it again before that.
     */
    @GameTest(template = "empty", batch = "eris_server_stop")
    public static void stopFromAnotherThreadEndsTheLoop(GameTestHelper helper) throws Exception {
        MinecraftServer server = server(helper);
        Field running = MinecraftServer.class.getDeclaredField("running");
        running.setAccessible(true);
        Thread other = new Thread(() -> info().stop(), "eris-stop-probe");
        try {
            other.start();
            other.join();
            require(helper, !server.isRunning(), "the server keeps running");
        } finally {
            running.setBoolean(server, true);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aFeedbackSenderHearsItsOwnCommandOnly(GameTestHelper helper) {
        List<String> heard = new ArrayList<>();
        CommandSenderBridge sender =
                PluginService.bridge().commands().feedbackSender(heard::add).orElseThrow();
        require(helper, sender.hasPermission("minecraft.command.time"), "not an operator");
        require(
                helper,
                PluginService.bridge().commands().dispatch(sender, "time query daytime"),
                "not dispatched");
        require(
                helper,
                heard.size() == 1 && heard.get(0).contains("commands.time.query"),
                "heard " + heard);
        sender.sendMessage("plain");
        require(helper, heard.get(1).contains("plain"), "heard " + heard);
        var stack = ((StackSender) sender).commandSource();
        require(
                helper,
                PluginService.bridge().sender(stack) == sender,
                "the command's stack is not answered as the same sender");
        helper.succeed();
    }

    private static ServerPlayer join(MinecraftServer server, String name) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
        ServerPlayer player =
                new ServerPlayer(
                        server,
                        server.overworld(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }
}
