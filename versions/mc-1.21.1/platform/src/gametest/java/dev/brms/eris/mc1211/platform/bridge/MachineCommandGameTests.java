// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** A mod machine gains no rights through commands (ADR-040 section 6, M2). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MachineCommandGameTests {

    private MachineCommandGameTests() {}

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer player(GameTestHelper helper, UUID id) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-c-" + id.toString().substring(0, 8)), false);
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

    private static void run(GameTestHelper helper, CommandSourceStack source, BlockPos pos) {
        server(helper)
                .getCommands()
                .performPrefixedCommand(
                        source.withSuppressedOutput(),
                        "setblock "
                                + pos.getX()
                                + " "
                                + pos.getY()
                                + " "
                                + pos.getZ()
                                + " minecraft:stone");
    }

    @GameTest(template = "empty")
    public static void anOperatorsMachineRunsNoOperatorCommandButASignStillWorks(
            GameTestHelper helper) {
        require(helper, PluginService.active(), "the test server runs plugins");
        UUID id = UUID.randomUUID();
        ServerPlayer owner = player(helper, id);
        server(helper).getPlayerList().op(owner.getGameProfile());
        try {
            FakePlayer fake =
                    FakePlayerFactory.get(helper.getLevel(), new GameProfile(id, "Deployer"));
            BlockPos pos = helper.absolutePos(new BlockPos(1, 3, 1));
            CommandSourceStack own = fake.createCommandSourceStack();
            require(helper, MixinAudit.isApplied("EntityCommandSourceMixin"), "mixin applied");
            require(helper, !own.hasPermission(1), "level 0 for the machine");
            require(helper, owner.createCommandSourceStack().hasPermission(2), "the player keeps");
            run(helper, own, pos);
            require(helper, helper.getLevel().getBlockState(pos).isAir(), "no operator command");
            // A sign builds its own source with level 2, for everybody.
            run(helper, own.withPermission(2), pos);
            require(helper, helper.getLevel().getBlockState(pos).is(Blocks.STONE), "a sign works");
        } finally {
            server(helper).getPlayerList().deop(owner.getGameProfile());
            server(helper).getPlayerList().remove(owner);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aProviderThatGrantsTheOwnerEverythingGrantsTheMachineNothing(
            GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        ServerPlayer owner = player(helper, id);
        PermissionProvider everything =
                new PermissionProvider() {
                    @Override
                    public Tri check(UUID subject, String node) {
                        return subject.equals(id) ? Tri.TRUE : Tri.UNDEFINED;
                    }
                };
        Subscription registration = ErisPermissions.get().addProvider(everything);
        try {
            var root = server(helper).getCommands().getDispatcher().getRoot();
            var node = root.getChild("gamemode");
            require(helper, node.canUse(owner.createCommandSourceStack()), "the owner is granted");
            FakePlayer fake = FakePlayerFactory.get(helper.getLevel(), new GameProfile(id, "[IF]"));
            require(helper, !node.canUse(fake.createCommandSourceStack()), "not the machine");
        } finally {
            registration.close();
            server(helper).getPlayerList().remove(owner);
        }
        helper.succeed();
    }
}
