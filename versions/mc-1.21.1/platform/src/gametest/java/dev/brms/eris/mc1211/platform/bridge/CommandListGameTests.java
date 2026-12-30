// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.tree.CommandNode;
import dev.brms.eris.bridge.PlayerCommandList;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.CommandListSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** In-game tests of the command list hook of ADR-069 track 2. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class CommandListGameTests {

    private static final String BATCH = "eris_command_list";

    private CommandListGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {
        List<List<String>> trees(GameTestHelper helper) {
            channel.runPendingTasks();
            List<List<String>> trees = new ArrayList<>();
            var buildContext =
                    net.minecraft.commands.Commands.createValidationContext(
                            helper.getLevel().registryAccess());
            for (Object packet : channel.outboundMessages()) {
                if (packet instanceof ClientboundCommandsPacket commands) {
                    trees.add(
                            commands.getRoot(buildContext).getChildren().stream()
                                    .map(CommandNode<SharedSuggestionProvider>::getName)
                                    .toList());
                }
            }
            return trees;
        }
    }

    private static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-c-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(
                connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return new Mock(player, channel);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    public static void aHiddenLabelLeavesOnlyTheListAndStillRuns(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("CommandListMixin"), "CommandListMixin not applied");
        require(helper, CommandListSupport.handler() == null, "on without listeners");
        ErisGameBridge bridge = PluginService.bridge();
        var server = helper.getLevel().getServer();
        List<PlayerCommandList> seen = new ArrayList<>();
        Mock idle = mock(helper);
        idle.channel().outboundMessages().clear();
        server.getCommands().sendCommands(idle.player());
        List<List<String>> plain = idle.trees(helper);
        require(helper, plain.size() == 1 && plain.get(0).contains("help"), "plain " + plain);

        Subscription subscription =
                bridge.hooks()
                        .commandList()
                        .subscribe((PlayerCommandList e) -> {
                            seen.add(e);
                            e.hide("help");
                            e.hide("no-such-label");
                            // A resend asked for from inside the event must not loop.
                            server.getCommands()
                                    .sendCommands(
                                            server.getPlayerList().getPlayer(e.player().uuid()));
                        });
        Mock joined = mock(helper);
        idle.channel().outboundMessages().clear();
        server.getCommands().sendCommands(idle.player());
        server.getCommands().sendCommands(idle.player());
        require(helper, idle.trees(helper).isEmpty(), "sent at once");
        helper.runAfterDelay(
                10,
                () -> {
                    try {
                        List<List<String>> login = joined.trees(helper);
                        require(helper, login.size() == 1, "one tree at login: " + login.size());
                        require(helper, !login.get(0).contains("help"), "help not hidden");
                        List<List<String>> resent = idle.trees(helper);
                        require(
                                helper,
                                resent.size() == 1,
                                "one tree per player: " + resent.size());
                        List<String> expected = new ArrayList<>(plain.get(0));
                        expected.remove("help");
                        require(helper, resent.get(0).equals(expected), "other labels changed");
                        require(helper, seen.size() == 2, "asked " + seen.size());
                        require(helper, seen.get(0).labels().contains("help"), "labels");
                        require(
                                helper,
                                server.getCommands().getDispatcher().getRoot().getChild("help")
                                        != null,
                                "the dispatcher lost the command");
                    } finally {
                        subscription.close();
                        server.getPlayerList().remove(joined.player());
                        server.getPlayerList().remove(idle.player());
                    }
                    require(helper, CommandListSupport.handler() == null, "stayed on");
                    helper.succeed();
                });
    }
}
