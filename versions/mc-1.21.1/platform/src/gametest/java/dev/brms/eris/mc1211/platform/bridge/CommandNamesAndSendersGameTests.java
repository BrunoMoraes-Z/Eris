// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.SenderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.vehicle.MinecartCommandBlock;
import net.minecraft.world.level.BaseCommandBlock;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-034 Amendment A on the live server: the permission target of an alias, the two directions of
 * the {@code minecraft.command.<x>} / {@code command.<x>} alias in the permission layer, and the
 * entity and command-block senders.
 */
@SuppressWarnings("try") // providers are scoped by try-with-resources and never read
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CommandNamesAndSendersGameTests {

    private CommandNamesAndSendersGameTests() {}

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        return new ErisGameBridge(server(helper), System.getLogger("eris-test"));
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    /** A real player in the player list, not an op. */
    private static ServerPlayer player(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-n-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        server(helper).getPlayerList().remove(player);
    }

    private static Subscription provider(String node, Tri answer) {
        return ErisPermissions.get()
                .addProvider((subject, asked) -> asked.equals(node) ? answer : Tri.UNDEFINED);
    }

    private static boolean usable(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String input) {
        var parsed = dispatcher.parse(input, source);
        return parsed.getExceptions().isEmpty()
                && !parsed.getReader().canRead()
                && parsed.getContext().getLastChild().getCommand() != null;
    }

    private static PermissionsBridge permissions(GameTestHelper helper) {
        PermissionsBridge permissions = PermissionService.permissions();
        require(helper, permissions != null, "no permission service");
        return permissions;
    }

    // ---- permissionTarget ------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void tellResolvesToMsg(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        try {
            for (String alias : List.of("tell", "w", "minecraft:tell")) {
                String target = bridge.commands().permissionTarget(alias);
                require(helper, "msg".equals(target), alias + " gave " + target);
            }
            require(
                    helper,
                    "teammsg".equals(bridge.commands().permissionTarget("tm")),
                    "tm gave " + bridge.commands().permissionTarget("tm"));
            // vanilla registers tp as a redirect to teleport, so Paper names it teleport.
            require(
                    helper,
                    "teleport".equals(bridge.commands().permissionTarget("tp"))
                            && "teleport".equals(bridge.commands().permissionTarget("teleport")),
                    "tp gave " + bridge.commands().permissionTarget("tp"));
            require(
                    helper,
                    "gamemode".equals(bridge.commands().permissionTarget("gamemode")),
                    "a command without a redirect is its own target");
            require(
                    helper,
                    "eris_no_such".equals(bridge.commands().permissionTarget("eris_no_such")),
                    "an unknown label is its own target");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    // ---- gate direction --------------------------------------------------------------------

    /** A provider that manages Paper's name {@code minecraft.command.tp} gates {@code /tp}. */
    @GameTest(template = "empty")
    public static void aProviderManagingThePaperNameGatesTheCommand(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher =
                server(helper).getCommands().getDispatcher();
        ServerPlayer player = player(helper);
        try {
            CommandSourceStack op = player.createCommandSourceStack().withPermission(4);
            CommandSourceStack nonOp = player.createCommandSourceStack().withPermission(0);
            require(helper, usable(dispatcher, op, "tp 0 0 0"), "stock allows an operator");
            require(helper, !usable(dispatcher, nonOp, "tp 0 0 0"), "stock denies a non-op");
            // /tp redirects to /teleport in vanilla: Paper's name for it is
            // minecraft.command.teleport.
            String paper =
                    "minecraft.command."
                            + ((ErisRootNode) dispatcher.getRoot()).redirectTarget("tp");
            try (Subscription ignored = provider(paper, Tri.FALSE)) {
                require(helper, !usable(dispatcher, op, "tp 0 0 0"), paper + " denies");
            }
            try (Subscription ignored = provider(paper, Tri.TRUE)) {
                require(helper, usable(dispatcher, nonOp, "tp 0 0 0"), paper + " grants");
            }
            // A node with no redirect is asked by its own name.
            try (Subscription ignored = provider("minecraft.command.gamemode", Tri.TRUE)) {
                require(
                        helper,
                        usable(dispatcher, nonOp, "gamemode survival"),
                        "minecraft.command.gamemode grants");
            }
            // An alias asks the Paper name of its target: tell is msg.
            try (Subscription ignored = provider("minecraft.command.msg", Tri.FALSE)) {
                require(
                        helper,
                        !usable(dispatcher, op, "tell " + player.getName().getString() + " hi"),
                        "tell is gated by minecraft.command.msg");
            }
            // An explicit answer on command.<label> wins over the Paper name.
            try (Subscription a = provider(paper, Tri.FALSE);
                    Subscription b = provider("command.tp", Tri.TRUE)) {
                require(helper, usable(dispatcher, nonOp, "tp 0 0 0"), "command.tp wins");
            }
            require(helper, usable(dispatcher, op, "tp 0 0 0"), "back to stock");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    // ---- query direction -------------------------------------------------------------------

    /** {@code hasPermission("minecraft.command.<x>")} reads the real gate. */
    @GameTest(template = "empty")
    public static void hasPermissionOnThePaperNameReflectsTheGate(GameTestHelper helper) {
        PermissionsBridge permissions = permissions(helper);
        ServerPlayer player = player(helper);
        UUID id = player.getUUID();
        // The game's rule: the query without Paper's tree.
        try (VanillaRule rule = VanillaRule.off(helper)) {
            require(
                    helper,
                    permissions.check(id, "minecraft.command.list") == Tri.TRUE,
                    "a level-0 command reads true for a non-op");
            require(
                    helper,
                    permissions.check(id, "minecraft.command.ban") == Tri.FALSE,
                    "an op-only command reads false for a non-op");
            require(
                    helper,
                    permissions.check(id, "minecraft.command.tp") == Tri.FALSE,
                    "tp reads false for a non-op");
            // A provider granting command.tp to this subject is seen through the Paper name.
            try (Subscription ignored = provider("command.tp", Tri.TRUE)) {
                require(
                        helper,
                        permissions.check(id, "minecraft.command.tp") == Tri.TRUE,
                        "the real gate is open, the Paper name reads it");
            }
            // A provider answering the Paper name itself decides, no recursion into the gate.
            try (Subscription ignored = provider("minecraft.command.tp", Tri.TRUE)) {
                require(
                        helper,
                        permissions.check(id, "minecraft.command.tp") == Tri.TRUE,
                        "the explicit answer decides");
            }
            // A subject that no provider mentions keeps the stock gate.
            UUID other = UUID.randomUUID();
            try (Subscription ignored =
                    ErisPermissions.get()
                            .addProvider((subject, asked) ->
                                    subject.equals(id) && asked.equals("command.tp")
                                            ? Tri.TRUE
                                            : Tri.UNDEFINED)) {
                require(
                        helper,
                        permissions.check(other, "minecraft.command.tp") != Tri.TRUE,
                        "another subject is not granted");
            }
            // Not a root label of the tree: the ordinary resolution applies, no new node appears.
            int nodes = permissions.nodes().size();
            permissions.check(id, "minecraft.command.eris_no_such_command");
            permissions.check(id, "minecraft.command.tp");
            require(helper, permissions.nodes().size() == nodes, "a node was registered");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    // ---- senders ---------------------------------------------------------------------------

    private static final class PositionedBlock extends BaseCommandBlock {
        private final ServerLevel level;
        private final Vec3 position;

        PositionedBlock(ServerLevel level, Vec3 position) {
            this.level = level;
            this.position = position;
        }

        @Override
        public ServerLevel getLevel() {
            return level;
        }

        @Override
        public void onUpdated() {}

        @Override
        public Vec3 getPosition() {
            return position;
        }

        @Override
        public CommandSourceStack createCommandSourceStack() {
            return new CommandSourceStack(
                    this,
                    position,
                    Vec2.ZERO,
                    level,
                    2,
                    "@",
                    Component.literal("@"),
                    level.getServer(),
                    null);
        }

        @Override
        public boolean isValid() {
            return true;
        }
    }

    /** {@code /execute as <sheep> run <plugin command>} reaches the plugin with the entity. */
    @GameTest(template = "empty")
    public static void executeAsAnEntityGivesAnEntitySender(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Sheep sheep = EntityType.SHEEP.create(helper.getLevel());
        sheep.moveTo(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        helper.getLevel().addFreshEntity(sheep);
        helper.runAfterDelay(2, () -> executeAsBody(helper, bridge, sheep));
    }

    private static void executeAsBody(GameTestHelper helper, ErisGameBridge bridge, Sheep sheep) {
        List<CommandSenderBridge> seen = new ArrayList<>();
        try (Subscription ignored =
                bridge.commands()
                        .register(
                                "eristestentitysender",
                                List.of(),
                                (sender, label, args) -> {
                                    seen.add(sender);
                                    return true;
                                })) {
            boolean ran =
                    bridge.commands()
                            .dispatch(
                                    bridge.console(),
                                    "execute as " + sheep.getUUID() + " run eristestentitysender");
            require(helper, ran && seen.size() == 1, "the command ran=" + ran + " seen=" + seen);
            CommandSenderBridge sender = seen.get(0);
            require(helper, sender.kind() == SenderKind.ENTITY, "kind is " + sender.kind());
            EntityBridge entity = sender.entity();
            require(
                    helper,
                    entity != null && entity.uuid().equals(sheep.getUUID()),
                    "entity() is " + entity);
            require(helper, sender.blockOrigin() == null, "an entity has no block origin");
            require(
                    helper,
                    bridge.console().entity() == null && bridge.console().blockOrigin() == null,
                    "the console has neither");
        } finally {
            sheep.discard();
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCommandBlockSenderHasABlockOrigin(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerLevel level = helper.getLevel();
        List<CommandSenderBridge> seen = new ArrayList<>();
        try (Subscription ignored =
                bridge.commands()
                        .register(
                                "eristestblocksender",
                                List.of(),
                                (sender, label, args) -> {
                                    seen.add(sender);
                                    return true;
                                })) {
            PositionedBlock block = new PositionedBlock(level, new Vec3(10.5, 64.5, -3.5));
            CommandSenderBridge blockSender = bridge.sender(block.createCommandSourceStack());
            require(
                    helper,
                    bridge.commands().dispatch(blockSender, "eristestblocksender")
                            && seen.size() == 1,
                    "the block's command did not run");
            CommandSenderBridge sender = seen.get(0);
            require(helper, sender.kind() == SenderKind.COMMAND_BLOCK, "kind is " + sender.kind());
            LocationRecord origin = sender.blockOrigin();
            require(
                    helper,
                    origin != null
                            && origin.worldKey().equals(level.dimension().location().toString())
                            && origin.x() == 10
                            && origin.y() == 64
                            && origin.z() == -4,
                    "blockOrigin is " + origin);
            require(helper, sender.entity() == null, "a command block has no entity");

            // The minecart is an entity sender of its own kind and has no block origin.
            seen.clear();
            MinecartCommandBlock cart =
                    new MinecartCommandBlock(EntityType.COMMAND_BLOCK_MINECART, level);
            CommandSenderBridge cartSender =
                    bridge.sender(cart.getCommandBlock().createCommandSourceStack());
            require(
                    helper,
                    bridge.commands().dispatch(cartSender, "eristestblocksender")
                            && seen.size() == 1,
                    "the minecart's command did not run");
            CommandSenderBridge seenCart = seen.get(0);
            require(
                    helper,
                    seenCart.kind() == SenderKind.COMMAND_BLOCK_MINECART
                            && seenCart.entity() != null
                            && seenCart.entity().uuid().equals(cart.getUUID())
                            && seenCart.blockOrigin() == null,
                    "the minecart sender is wrong: " + seenCart.kind() + " " + seenCart.entity());
        } finally {
            bridge.close();
        }
        helper.succeed();
    }
}
