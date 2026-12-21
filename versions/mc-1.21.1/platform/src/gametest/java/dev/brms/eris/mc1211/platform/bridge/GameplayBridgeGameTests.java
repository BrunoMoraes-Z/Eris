// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.EntityDamage;
import dev.brms.eris.bridge.EntityInteract;
import dev.brms.eris.bridge.ExplosionBlocks;
import dev.brms.eris.bridge.PistonMove;
import dev.brms.eris.bridge.PlayerInteract;
import dev.brms.eris.bridge.SignEdit;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBlocks;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of milestone M4's gameplay hooks: interaction, entity interaction, damage,
 * explosions, pistons and sign edits. Each test proves that the hook fires with the right payload,
 * that a plugin cancel leaves blocks and entities (a mod block included) untouched, and that an
 * unsubscribed hook costs nothing (no listener left on the bus).
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GameplayBridgeGameTests {

    private GameplayBridgeGameTests() {}

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-g-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static BlockPos spot(GameTestHelper helper, int dx, int dy, int dz) {
        return helper.absolutePos(new BlockPos(dx, 2 + dy, dz));
    }

    private static void rightClick(ServerPlayer player, BlockPos pos, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        player.gameMode.useItemOn(
                player,
                player.serverLevel(),
                stack,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    @GameTest(template = "empty")
    public static void aCancelledRightClickLeavesAModBlockAndTheItemAlone(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos machine = spot(helper, 2, 0, 0);
        BlockPos above = machine.above();
        helper.getLevel().setBlock(machine, TestModBlocks.MACHINE.defaultBlockState(), 3);
        helper.getLevel().setBlock(above, Blocks.AIR.defaultBlockState(), 3);
        AtomicInteger fired = new AtomicInteger();
        boolean[] deny = {true};
        PlayerInteract[] last = new PlayerInteract[1];
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .interact()
                        .subscribe((PlayerInteract event) -> {
                            fired.incrementAndGet();
                            last[0] = event;
                            event.useBlock(!deny[0]);
                            event.useItem(!deny[0]);
                        });
        try {
            rightClick(player, machine, new ItemStack(Items.OAK_LOG, 4));
            require(helper, fired.get() == 1, "the hook fired once: " + fired.get());
            require(
                    helper,
                    last[0].kind() == PlayerInteract.Kind.RIGHT_CLICK_BLOCK
                            && last[0].block().get().y() == machine.getY()
                            && last[0].face().get() == dev.brms.eris.bridge.BlockSide.UP
                            && !last[0].offHand()
                            && last[0].item().count() == 4,
                    "payload: " + last[0].kind() + " " + last[0].face());
            require(helper, helper.getLevel().getBlockState(above).isAir(), "nothing placed");
            require(
                    helper,
                    helper.getLevel().getBlockState(machine).is(TestModBlocks.MACHINE),
                    "the mod block is untouched");
            require(helper, player.getMainHandItem().getCount() == 4, "the stack keeps its count");

            deny[0] = false;
            rightClick(player, machine, new ItemStack(Items.OAK_LOG, 4));
            require(
                    helper,
                    helper.getLevel().getBlockState(above).is(Blocks.OAK_LOG),
                    "an allowed click places the log");

            // Only the item denied: the block is used but the log is not placed.
            helper.getLevel().setBlock(above, Blocks.AIR.defaultBlockState(), 3);
            subscription.close();
            subscription =
                    bridge.blocks()
                            .gameplay()
                            .interact()
                            .subscribe((PlayerInteract event) -> event.useItem(false));
            rightClick(player, machine, new ItemStack(Items.OAK_LOG, 4));
            require(
                    helper,
                    helper.getLevel().getBlockState(above).isAir(),
                    "a denied item places nothing");

            // Left click: START_DESTROY_BLOCK fires the hook once with LEFT_CLICK_BLOCK.
            subscription.close();
            subscription =
                    bridge.blocks()
                            .gameplay()
                            .interact()
                            .subscribe((PlayerInteract event) -> {
                                last[0] = event;
                                event.useBlock(false);
                                event.useItem(false);
                            });
            last[0] = null;
            player.gameMode.handleBlockBreakAction(
                    machine,
                    ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                    Direction.UP,
                    helper.getLevel().getMaxBuildHeight(),
                    1);
            require(
                    helper,
                    last[0] != null && last[0].kind() == PlayerInteract.Kind.LEFT_CLICK_BLOCK,
                    "left click fired");
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        require(
                helper,
                !bridge.blocks().gameplay().interact().hasSubscribers(),
                "the hook is unsubscribed");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fakePlayersStayOutOfTheInteractHook(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos pos = spot(helper, 4, 0, 0);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        AtomicInteger fired = new AtomicInteger();
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .interact()
                        .subscribe((PlayerInteract event) -> fired.incrementAndGet());
        try {
            var fake = FakePlayerFactory.getMinecraft(helper.getLevel());
            fake.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_LOG, 1));
            fake.gameMode.useItemOn(
                    fake,
                    helper.getLevel(),
                    fake.getMainHandItem(),
                    InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            require(helper, fired.get() == 0, "a fake player is skipped (ADR-016 default)");
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCancelledEntityInteractionLeavesTheEntityAlone(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        Sheep sheep = helper.spawn(EntityType.SHEEP, 3, 2, 3);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));
        AtomicInteger fired = new AtomicInteger();
        boolean[] cancel = {true};
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .interactEntity()
                        .subscribe((EntityInteract event) -> {
                            fired.incrementAndGet();
                            event.cancelled(cancel[0]);
                        });
        try {
            player.interactOn(sheep, InteractionHand.MAIN_HAND);
            require(helper, fired.get() == 1, "the hook fired once: " + fired.get());
            require(helper, !sheep.isSheared(), "a cancelled interaction does not shear");
            cancel[0] = false;
            player.interactOn(sheep, InteractionHand.MAIN_HAND);
            require(helper, sheep.isSheared(), "an allowed one shears");
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void damageCanBeCancelledAndChangedForVanillaAndModDamage(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 3, 2, 3);
        float start = pig.getHealth();
        AtomicInteger fired = new AtomicInteger();
        double[] amount = {-1};
        boolean[] cancel = {true};
        String[] type = new String[1];
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .damage()
                        .subscribe((EntityDamage event) -> {
                            fired.incrementAndGet();
                            type[0] = event.damageTypeKey();
                            event.cancelled(cancel[0]);
                            if (amount[0] >= 0) {
                                event.amount(amount[0]);
                            }
                        });
        try {
            boolean hurt = pig.hurt(helper.getLevel().damageSources().generic(), 4.0F);
            require(helper, fired.get() == 1, "fired: " + fired.get());
            require(helper, "minecraft:generic".equals(type[0]), "type " + type[0]);
            require(helper, !hurt && pig.getHealth() == start, "a cancel takes no damage");

            cancel[0] = false;
            amount[0] = 1.0;
            pig.hurt(helper.getLevel().damageSources().generic(), 4.0F);
            require(
                    helper,
                    Math.abs(pig.getHealth() - (start - 1.0F)) < 0.01F,
                    "the changed amount applies: " + pig.getHealth());

            // Damage by a real player entity: the direct and causing entities are reported.
            ServerPlayer player = mockPlayer(helper);
            try {
                boolean[] sawDamager = {false};
                subscription.close();
                subscription =
                        bridge.blocks()
                                .gameplay()
                                .damage()
                                .subscribe((EntityDamage event) ->
                                        sawDamager[0] =
                                                event.damager().isPresent()
                                                        && event.causing().isPresent());
                pig.hurt(helper.getLevel().damageSources().playerAttack(player), 1.0F);
                require(helper, sawDamager[0], "the attacker is reported");
            } finally {
                removePlayer(helper, player);
            }
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anExplosionBlockListIsMutableAndCancellableForModBlocks(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos centre = spot(helper, 4, 1, 4);
        BlockPos dirt = centre.east();
        BlockPos machine = centre.west();
        for (BlockPos p : List.of(centre, dirt, machine)) {
            helper.getLevel().setBlock(p, Blocks.AIR.defaultBlockState(), 3);
        }
        AtomicInteger fired = new AtomicInteger();
        int[] mode = {0}; // 0 spare the machine, 1 cancel
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .explosion()
                        .subscribe((ExplosionBlocks event) -> {
                            fired.incrementAndGet();
                            if (mode[0] == 1) {
                                event.cancelled(true);
                            } else {
                                event.blocks()
                                        .removeIf(p ->
                                                p.x() == machine.getX()
                                                        && p.y() == machine.getY()
                                                        && p.z() == machine.getZ());
                            }
                        });
        try {
            helper.getLevel().setBlock(dirt, Blocks.DIRT.defaultBlockState(), 3);
            helper.getLevel().setBlock(machine, TestModBlocks.MACHINE.defaultBlockState(), 3);
            helper.getLevel()
                    .explode(
                            null,
                            centre.getX() + 0.5,
                            centre.getY() + 0.5,
                            centre.getZ() + 0.5,
                            4.0F,
                            Level.ExplosionInteraction.TNT);
            require(helper, fired.get() == 1, "fired once: " + fired.get());
            require(helper, helper.getLevel().getBlockState(dirt).isAir(), "dirt was destroyed");
            require(
                    helper,
                    helper.getLevel().getBlockState(machine).is(TestModBlocks.MACHINE)
                            && helper.getLevel().getBlockEntity(machine) != null,
                    "the spared mod block and its block entity survive");

            mode[0] = 1;
            helper.getLevel().setBlock(dirt, Blocks.DIRT.defaultBlockState(), 3);
            helper.getLevel()
                    .explode(
                            null,
                            centre.getX() + 0.5,
                            centre.getY() + 0.5,
                            centre.getZ() + 0.5,
                            4.0F,
                            Level.ExplosionInteraction.TNT);
            require(
                    helper,
                    helper.getLevel().getBlockState(dirt).is(Blocks.DIRT),
                    "a cancelled explosion destroys no block");
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void aCancelledPistonMovesNothing(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos piston = spot(helper, 2, 0, 5);
        BlockPos stone = piston.above();
        BlockPos power = piston.east();
        helper.getLevel().setBlock(power, Blocks.AIR.defaultBlockState(), 3);
        helper.getLevel()
                .setBlock(
                        piston,
                        Blocks.PISTON
                                .defaultBlockState()
                                .setValue(PistonBaseBlock.FACING, Direction.UP),
                        18);
        helper.getLevel().setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
        AtomicInteger fired = new AtomicInteger();
        PistonMove[] last = new PistonMove[1];
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .piston()
                        .subscribe((PistonMove event) -> {
                            BlockCoord at = event.position();
                            if (!event.worldKey()
                                            .equals(
                                                    helper.getLevel()
                                                            .dimension()
                                                            .location()
                                                            .toString())
                                    || at.x() != piston.getX()
                                    || at.y() != piston.getY()
                                    || at.z() != piston.getZ()) {
                                return; // another test's piston: the hook is global
                            }
                            fired.incrementAndGet();
                            last[0] = event;
                            event.cancelled(true);
                        });
        helper.getLevel().setBlock(power, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        helper.runAfterDelay(
                6,
                () -> {
                    try {
                        require(helper, fired.get() >= 1, "fired: " + fired.get());
                        require(
                                helper,
                                last[0].extending()
                                        && last[0].direction() == dev.brms.eris.bridge.BlockSide.UP
                                        && last[0].moved().size() == 1
                                        && last[0].moved().get(0).y() == stone.getY(),
                                "payload lists the block it would push: " + last[0].moved());
                        require(
                                helper,
                                helper.getLevel().getBlockState(stone).is(Blocks.STONE)
                                        && !helper.getLevel()
                                                .getBlockState(piston)
                                                .getValue(PistonBaseBlock.EXTENDED),
                                "a cancelled piston neither extends nor moves the block");
                    } finally {
                        subscription.close();
                    }
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void aSignEditCanBeCancelledAndRewrittenThroughTheMixin(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        require(
                helper,
                MixinAudit.isApplied("ServerGamePacketListenerImplSignMixin"),
                "ServerGamePacketListenerImplSignMixin applied");
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 6, 0, 6);
        helper.getLevel().setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        SignBlockEntity sign = (SignBlockEntity) helper.getLevel().getBlockEntity(pos);
        sign.setAllowedPlayerEditor(player.getUUID());
        int[] mode = {0}; // 0 cancel, 1 rewrite
        SignEdit[] last = new SignEdit[1];
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .signEdit()
                        .subscribe((SignEdit event) -> {
                            if (!event.player().uuid().equals(player.getUUID())) {
                                return; // another test's sign edit, delivered to every subscriber
                            }
                            last[0] = event;
                            if (mode[0] == 0) {
                                event.cancelled(true);
                            } else {
                                event.linesJson(
                                        List.of(
                                                "{\"text\":\"[Shop]\",\"color\":\"red\"}",
                                                "{\"text\":\"b\"}",
                                                "{\"text\":\"c\"}",
                                                "{\"text\":\"d\"}"));
                            }
                        });
        player.connection.handleSignUpdate(
                new ServerboundSignUpdatePacket(pos, true, "a", "b", "c", "d"));
        helper.runAfterDelay(
                4,
                () -> {
                    try {
                        require(helper, last[0] != null, "the hook fired");
                        require(
                                helper,
                                last[0].lines().equals(List.of("a", "b", "c", "d"))
                                        && last[0].front(),
                                "payload lines " + last[0].lines());
                        require(
                                helper,
                                sign.getFrontText().getMessage(0, false).getString().isEmpty(),
                                "a cancelled edit stores nothing");
                    } catch (RuntimeException | Error e) {
                        // A failed check must not leave a cancelling subscriber behind.
                        subscription.close();
                        removePlayer(helper, player);
                        throw e;
                    }
                    mode[0] = 1;
                    sign.setAllowedPlayerEditor(player.getUUID());
                    player.connection.handleSignUpdate(
                            new ServerboundSignUpdatePacket(pos, true, "a", "b", "c", "d"));
                    helper.runAfterDelay(
                            4,
                            () -> {
                                try {
                                    var line = sign.getFrontText().getMessage(0, false);
                                    require(
                                            helper,
                                            line.getString().equals("[Shop]")
                                                    && line.getStyle().getColor() != null,
                                            "the rewritten, coloured line is stored: " + line);
                                    require(
                                            helper,
                                            sign.getFrontText()
                                                    .getMessage(1, false)
                                                    .getString()
                                                    .equals("b"),
                                            "and the others");
                                } finally {
                                    subscription.close();
                                    removePlayer(helper, player);
                                }
                                helper.succeed();
                            });
                });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void aSignEditThatVanillaWouldRefuseReachesNoPlugin(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 8, 0, 8);
        helper.getLevel().setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        SignBlockEntity sign = (SignBlockEntity) helper.getLevel().getBlockEntity(pos);
        AtomicInteger fired = new AtomicInteger();
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .signEdit()
                        .subscribe((SignEdit event) -> {
                            if (event.player().uuid().equals(player.getUUID())) {
                                fired.incrementAndGet();
                            }
                        });
        // Not the allowed editor: vanilla ignores the packet, so the event must not fire.
        sign.setAllowedPlayerEditor(null);
        player.connection.handleSignUpdate(
                new ServerboundSignUpdatePacket(pos, true, "a", "b", "c", "d"));
        helper.runAfterDelay(
                4,
                () -> {
                    try {
                        require(helper, fired.get() == 0, "no event for a non-editor");
                    } catch (RuntimeException | Error e) {
                        subscription.close();
                        removePlayer(helper, player);
                        throw e;
                    }
                    // Waxed: the editor is right but the sign cannot be edited.
                    sign.setAllowedPlayerEditor(player.getUUID());
                    sign.setWaxed(true);
                    player.connection.handleSignUpdate(
                            new ServerboundSignUpdatePacket(pos, true, "a", "b", "c", "d"));
                    helper.runAfterDelay(
                            4,
                            () -> {
                                try {
                                    require(helper, fired.get() == 0, "no event for a waxed sign");
                                } finally {
                                    subscription.close();
                                    removePlayer(helper, player);
                                }
                                helper.succeed();
                            });
                });
    }

    @GameTest(template = "empty")
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void aSignEditShowsThePlayerTheFilteredText(GameTestHelper helper)
            throws ReflectiveOperationException {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        player.updateOptions(
                new net.minecraft.server.level.ClientInformation(
                        "en_us",
                        8,
                        net.minecraft.world.entity.player.ChatVisiblity.FULL,
                        true,
                        0,
                        net.minecraft.world.entity.HumanoidArm.RIGHT,
                        true,
                        true));
        BlockPos pos = spot(helper, 10, 0, 8);
        helper.getLevel().setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        SignBlockEntity sign = (SignBlockEntity) helper.getLevel().getBlockEntity(pos);
        sign.setAllowedPlayerEditor(player.getUUID());
        List<String>[] seen = new List[1];
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .signEdit()
                        .subscribe((SignEdit event) -> {
                            if (event.player().uuid().equals(player.getUUID())) {
                                seen[0] = event.lines();
                            }
                        });
        try {
            var method =
                    net.minecraft.server.network.ServerGamePacketListenerImpl.class
                            .getDeclaredMethod(
                                    "updateSignText",
                                    ServerboundSignUpdatePacket.class,
                                    List.class);
            method.setAccessible(true);
            method.invoke(
                    player.connection,
                    new ServerboundSignUpdatePacket(pos, true, "bad", "ok", "", ""),
                    List.of(
                            net.minecraft.server.network.FilteredText.fullyFiltered("bad"),
                            net.minecraft.server.network.FilteredText.passThrough("ok"),
                            net.minecraft.server.network.FilteredText.passThrough(""),
                            net.minecraft.server.network.FilteredText.passThrough("")));
            require(
                    helper,
                    seen[0] != null && seen[0].get(0).isEmpty() && seen[0].get(1).equals("ok"),
                    "a filtering client's plugin sees the filtered text: " + seen[0]);
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aHookIsSkippedWhenAModAlreadyCancelledTheEvent(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 12, 0, 0);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        AtomicInteger fired = new AtomicInteger();
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .interact()
                        .subscribe((PlayerInteract event) -> fired.incrementAndGet());
        java.util.function.Consumer<
                        net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
                                .RightClickBlock>
                modVeto = event -> event.setCanceled(true);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.bus.api.EventPriority.HIGH,
                false,
                net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock
                        .class,
                modVeto);
        try {
            rightClick(player, pos, new ItemStack(Items.OAK_LOG, 1));
            require(helper, fired.get() == 0, "a cancel by a mod keeps the plugin hook silent");
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(modVeto);
            subscription.close();
            removePlayer(helper, player);
        }
        helper.succeed();
    }
}
