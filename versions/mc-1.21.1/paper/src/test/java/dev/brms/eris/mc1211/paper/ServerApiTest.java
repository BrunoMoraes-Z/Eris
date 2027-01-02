// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.DataPackInfo;
import dev.brms.eris.bridge.ResourcePack;
import dev.brms.eris.bridge.ServerSettings;
import io.papermc.paper.datapack.Datapack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.packs.DataPack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The server members of ADR-072 (piece C2) against the fake bridge. */
@SuppressWarnings({"removal", "deprecation"}) // the old forms are what plugins call
class ServerApiTest {

    @TempDir Path root;

    private FakeBridge bridge;
    private ErisServer server;

    @BeforeEach
    void start() throws Exception {
        bridge = new FakeBridge();
        bridge.serverInfo.pluginsFolder = Files.createDirectories(root.resolve("plugins"));
        server = new ErisServer(bridge);
    }

    /** The interface plugins call: the class's override has the stub's raw signature. */
    private org.bukkit.Server api() {
        return server;
    }

    private static ServerSettings settings(Optional<ResourcePack> pack) {
        return new ServerSettings(
                7,
                5,
                "minecraft:flat",
                false,
                true,
                true,
                true,
                false,
                false,
                true,
                1234,
                List.of("vanilla", "file/a"),
                List.of("file/b"),
                pack);
    }

    @Test
    void everySettingAnswersWhatThePlatformRead() {
        bridge.serverInfo.settings = settings(Optional.empty());

        assertThat(server.getViewDistance()).isEqualTo(7);
        assertThat(server.getSimulationDistance()).isEqualTo(5);
        assertThat(server.getWorldType()).isEqualTo("minecraft:flat");
        assertThat(server.getGenerateStructures()).isFalse();
        assertThat(server.getAllowFlight()).isTrue();
        assertThat(server.isHardcore()).isTrue();
        assertThat(server.getHideOnlinePlayers()).isTrue();
        assertThat(server.isLoggingIPs()).isFalse();
        assertThat(server.isEnforcingSecureProfiles()).isFalse();
        assertThat(server.isAcceptingTransfers()).isTrue();
        assertThat(server.getMaxWorldSize()).isEqualTo(1234);
        assertThat(server.getInitialEnabledPacks()).containsExactly("vanilla", "file/a");
        assertThat(server.getInitialDisabledPacks()).containsExactly("file/b");
        assertThat(server.getResourcePack()).isEmpty();
        assertThat(server.getResourcePackHash()).isEmpty();
        assertThat(server.getResourcePackPrompt()).isEmpty();
        assertThat(server.isResourcePackRequired()).isFalse();
        assertThat(server.getServerResourcePack()).isNull();
        assertThat(server.getTickTimes()).containsExactly(1L, 2L);
        assertThat(server.shouldSendChatPreviews()).isFalse();
    }

    @Test
    void theServersPackAnswersAsPapers() {
        UUID id = UUID.randomUUID();
        bridge.serverInfo.settings =
                settings(
                        Optional.of(
                                new ResourcePack(
                                        id,
                                        "http://packs/a.zip",
                                        "ab12",
                                        Optional.of("{\"text\":\"Take it\",\"color\":\"red\"}"),
                                        true)));

        assertThat(server.getResourcePack()).isEqualTo("http://packs/a.zip");
        assertThat(server.getResourcePackHash()).isEqualTo("AB12");
        assertThat(server.getResourcePackPrompt()).isEqualTo("\u00a7cTake it");
        assertThat(server.isResourcePackRequired()).isTrue();
        var pack = server.getServerResourcePack();
        assertThat(pack.getId()).isEqualTo(id);
        assertThat(pack.getHash()).isEqualTo("ab12");
        assertThat(pack.getPrompt()).isEqualTo("\u00a7cTake it");
    }

    @Test
    void writesReachTheBridgeWithPapersChecks() {
        server.setWhitelist(true);
        server.setWhitelistEnforced(true);
        assertThat(server.isWhitelistEnforced()).isTrue();
        assertThat(server.hasWhitelist()).isFalse();
        server.reloadWhitelist();
        server.setDefaultGameMode(GameMode.CREATIVE);
        server.setMotd("hi");
        server.motd(Component.text("red", NamedTextColor.RED));
        server.setMaxPlayers(3);
        server.savePlayers();
        server.shutdown();
        api().setMotd(null);

        assertThat(bridge.serverInfo.writes)
                .containsExactly(
                        "whitelist true",
                        "reload whitelist",
                        "mode CREATIVE",
                        "motd hi",
                        "motd \u00a7cred",
                        "limit 3",
                        "save players",
                        "motd ");
        assertThat(bridge.serverInfo.stopAsked).isTrue();
        assertThatThrownBy(() -> server.setMaxPlayers(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("maxPlayers must be >= 0");
        assertThatThrownBy(() -> server.setDefaultGameMode(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("GameMode cannot be null");
    }

    @Test
    void offTheServerThreadTheSaveIsWaitedForAndTheStopIsAtOnce() {
        java.util.concurrent.CompletableFuture.runAsync(server::shutdown).join();
        assertThat(bridge.serverInfo.stopAsked).isTrue();

        java.util.concurrent.CompletableFuture.runAsync(() -> server.setMaxPlayers(4)).join();
        assertThat(bridge.serverInfo.writes).isEmpty();
        server.mainQueue().drain();
        assertThat(bridge.serverInfo.writes).containsExactly("limit 4");

        var save = java.util.concurrent.CompletableFuture.runAsync(server::savePlayers);
        long deadline = System.nanoTime() + java.time.Duration.ofSeconds(30).toNanos();
        while (!save.isDone() && System.nanoTime() < deadline) {
            server.mainQueue().drain();
            Thread.onSpinWait();
        }
        save.join();
        assertThat(bridge.serverInfo.writes).containsExactly("limit 4", "save players");
    }

    /** Ten seconds without a tick: the call returns and the save is still made. */
    @Test
    void anUnansweredSaveReturnsAndIsStillMade() {
        java.util.concurrent.CompletableFuture.runAsync(server::savePlayers).join();
        assertThat(bridge.serverInfo.writes).isEmpty();
        server.mainQueue().drain();
        assertThat(bridge.serverInfo.writes).containsExactly("save players");
    }

    @Test
    void theTwoMessagesAreComponents() {
        assertThat(PlainTextComponentSerializer.plainText().serialize(server.permissionMessage()))
                .startsWith("I'm sorry");
        assertThat(PlainTextComponentSerializer.plainText().serialize(server.shutdownMessage()))
                .isEqualTo("Server closed");
    }

    @Test
    void bothDataPackManagersReadAndNeverWrite() {
        bridge.serverInfo.dataPacks.add(pack("vanilla", "COMPATIBLE", true, true));
        bridge.serverInfo.dataPacks.add(pack("file/old", "TOO_OLD", false, false));

        var manager = server.getDataPackManager();
        assertThat(manager.getDataPacks())
                .extracting(DataPack::getTitle)
                .containsExactly("T file/old", "T vanilla");
        DataPack vanilla = manager.getDataPack(NamespacedKey.minecraft("vanilla"));
        assertThat(vanilla.isEnabled()).isTrue();
        assertThat(vanilla.isRequired()).isTrue();
        assertThat(vanilla.getKey()).isEqualTo(NamespacedKey.minecraft("vanilla"));
        assertThat(manager.getDataPack(NamespacedKey.minecraft("none"))).isNull();

        var paper = server.getDatapackManager();
        assertThat(paper.getPacks())
                .extracting(Datapack::getName)
                .containsExactly("file/old", "vanilla");
        assertThat(paper.getEnabledPacks())
                .extracting(Datapack::getName)
                .containsExactly("vanilla");
        Datapack old = paper.getPack("file/old");
        assertThat(old.getCompatibility()).isEqualTo(Datapack.Compatibility.TOO_OLD);
        assertThat(old.isEnabled()).isFalse();
        assertThat(paper.getPack("none")).isNull();
        assertThatThrownBy(() -> old.setEnabled(true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static DataPackInfo pack(
            String name, String compatibility, boolean enabled, boolean required) {
        return new DataPackInfo(
                name, "{\"text\":\"T " + name + "\"}", "\"d\"", compatibility, enabled, required);
    }

    @Test
    void aFeedbackSenderIsAnOperatorWhoseMessagesReachTheConsumer() {
        List<Component> heard = new ArrayList<>();
        CommandSender sender = api().createCommandSender(heard::add);

        assertThat(sender).isNotInstanceOf(ConsoleCommandSender.class);
        assertThat(sender.getName()).isEqualTo("FeedbackForwardingSender");
        assertThat(sender.isOp()).isTrue();
        assertThat(sender.hasPermission("any.node")).isTrue();
        assertThatThrownBy(() -> sender.setOp(false))
                .isInstanceOf(UnsupportedOperationException.class);
        sender.sendMessage("\u00a7aplugin");
        bridge.feedbackSenders.get(0).sendComponent("{\"text\":\"from the game\"}");

        assertThat(heard)
                .extracting(PlainTextComponentSerializer.plainText()::serialize)
                .containsExactly("plugin", "from the game");
        assertThat(server.objects().sender(bridge.feedbackSenders.get(0))).isSameAs(sender);
    }

    @Test
    void aFailingConsumerDoesNotUnwindTheGame() {
        api().createCommandSender(message -> {
            throw new IllegalStateException("boom");
        });

        bridge.feedbackSenders.get(0).sendComponent("\"x\"");
    }

    @Test
    void aDispatchedCommandRunsAsTheFeedbackSender() {
        CommandSender sender = api().createCommandSender(message -> {});
        bridge.gameCommands.put("time", dev.brms.eris.bridge.CommandOwner.VANILLA);

        server.dispatchCommand(sender, "time query daytime");

        assertThat(bridge.dispatched.get(bridge.dispatched.size() - 1)[0])
                .isSameAs(bridge.feedbackSenders.get(0));
    }
}
