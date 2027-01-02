// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.EntityDamage;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Vetoable;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of ADR-028: a mod's veto reaches plugins that ask for it and is never undone by
 * them, a mod running after the bridge keeps the last word, and the re-entrancy guard.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VetoGameTests {

    private VetoGameTests() {}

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
                        new GameProfile(id, "eris-v-" + id.toString().substring(0, 8)), false);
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

    private static BlockPos spot(GameTestHelper helper, int dx, int dz) {
        return helper.absolutePos(new BlockPos(dx, 3, dz));
    }

    private static Consumer<BlockEvent.BreakEvent> modBreak(boolean cancel) {
        return event -> event.setCanceled(cancel);
    }

    @GameTest(template = "empty")
    public static void aCancelAwarePluginSeesAModCancelAndCannotUndoIt(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 10, 1);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        AtomicInteger fired = new AtomicInteger();
        AtomicInteger vetoed = new AtomicInteger();
        AtomicInteger sawCancelled = new AtomicInteger();
        Consumer<BlockEvent.BreakEvent> mod = modBreak(true);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, true, BlockEvent.BreakEvent.class, mod);
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .breakBlock()
                        .subscribe(
                                (BlockBreak event) -> {
                                    fired.incrementAndGet();
                                    if (event.vetoed()) {
                                        vetoed.incrementAndGet();
                                    }
                                    if (event.cancelled()) {
                                        sawCancelled.incrementAndGet();
                                    }
                                    // The plugin tries to un-cancel and to change the outcome.
                                    event.cancelled(false);
                                    event.exp(99);
                                    event.dropItems(true);
                                },
                                () -> true);
        try {
            boolean broken = player.gameMode.destroyBlock(pos);
            require(helper, fired.get() == 1, "the cancel-aware plugin ran once: " + fired.get());
            require(helper, vetoed.get() == 1, "it saw a vetoed payload");
            require(helper, sawCancelled.get() == 1, "isCancelled() was true on entry");
            require(helper, !broken, "the break stayed cancelled");
            require(
                    helper,
                    helper.getLevel().getBlockState(pos).is(Blocks.STONE),
                    "the block is still there: a plugin cannot un-cancel a mod");
        } finally {
            subscription.close();
            NeoForge.EVENT_BUS.unregister(mod);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPlainPluginIsNotCalledForAModCancelledEvent(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 11, 1);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        AtomicInteger fired = new AtomicInteger();
        Consumer<BlockEvent.BreakEvent> mod = modBreak(true);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, true, BlockEvent.BreakEvent.class, mod);
        Subscription subscription =
                bridge.blocks().hooks().breakBlock().subscribe(event -> fired.incrementAndGet());
        try {
            require(helper, !bridge.blocks().hooks().breakBlock().wantsCancelled(), "plain");
            player.gameMode.destroyBlock(pos);
            require(helper, fired.get() == 0, "a plain subscriber never sees a cancelled event");
            require(
                    helper,
                    helper.getLevel().getBlockState(pos).is(Blocks.STONE),
                    "the mod's cancel stands");
        } finally {
            subscription.close();
            NeoForge.EVENT_BUS.unregister(mod);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModAfterTheBridgeCannotUndoAPluginCancel(GameTestHelper helper) {
        // ADR-031 reverses ADR-028 decision 3: the plugin's cancel is final. The switch-off case
        // (the old "mods keep the last word") is FinalVetoGameTests.
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 12, 1);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        AtomicInteger fired = new AtomicInteger();
        // A LOWEST mod (after the bridge at LOW) un-cancels the plugin's cancel.
        Consumer<BlockEvent.BreakEvent> mod = modBreak(false);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, true, BlockEvent.BreakEvent.class, mod);
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .breakBlock()
                        .subscribe((BlockBreak event) -> {
                            fired.incrementAndGet();
                            event.cancelled(true);
                        });
        try {
            boolean broken = player.gameMode.destroyBlock(pos);
            require(helper, fired.get() == 1, "the plugin ran: " + fired.get());
            require(helper, !broken, "the plugin's cancel survived the LOWEST mod");
            require(helper, helper.getLevel().getBlockState(pos).is(Blocks.STONE), "block stays");
        } finally {
            subscription.close();
            NeoForge.EVENT_BUS.unregister(mod);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aNestedBreakOfTheSameBlockDoesNotReachPluginsTwice(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 13, 1);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        AtomicInteger fired = new AtomicInteger();
        AtomicInteger modSaw = new AtomicInteger();
        Consumer<BlockEvent.BreakEvent> mod = event -> modSaw.incrementAndGet();
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, true, BlockEvent.BreakEvent.class, mod);
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .breakBlock()
                        .subscribe((BlockBreak event) -> {
                            if (fired.incrementAndGet() == 1) {
                                // A plugin that breaks the same block from its listener.
                                player.gameMode.destroyBlock(pos);
                            }
                        });
        try {
            player.gameMode.destroyBlock(pos);
            require(helper, fired.get() == 1, "the nested break skipped plugins: " + fired.get());
            require(helper, modSaw.get() >= 2, "mods still saw the nested event: " + modSaw.get());
            require(helper, helper.getLevel().getBlockState(pos).isAir(), "the block broke");
            require(helper, BridgeReentry.depth() == 0, "the guard unwound");
        } finally {
            subscription.close();
            NeoForge.EVENT_BUS.unregister(mod);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theReentryGuardCapsTheDepthAndKeysBySubject(GameTestHelper helper) {
        Object a = new Object();
        Object b = new Object();
        BridgeReentry.Kind kind = BridgeReentry.Kind.BLOCK_BREAK;
        require(helper, BridgeReentry.enter(kind, a, 1L), "first entry");
        require(helper, !BridgeReentry.enter(kind, a, 1L), "same kind and subject is refused");
        require(helper, BridgeReentry.enter(kind, a, 2L), "another position is a cascade");
        require(
                helper,
                BridgeReentry.enter(BridgeReentry.Kind.ENTITY_DAMAGE, a, 1L),
                "another kind is a cascade");
        int pushed = 3;
        for (long i = 10; BridgeReentry.enter(kind, b, i); i++) {
            pushed++;
        }
        require(
                helper,
                // The one damage entry counts for the other cap.
                pushed == BridgeReentry.MAX_BREAK_DEPTH + 1 && BridgeReentry.depth() == pushed,
                "breaks are capped at " + BridgeReentry.MAX_BREAK_DEPTH + ": " + pushed);
        for (int i = 0; i < pushed; i++) {
            BridgeReentry.exit();
        }
        require(helper, BridgeReentry.depth() == 0, "unwound");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCancelAwarePluginSeesAModCancelledDamageAndItStays(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 3, 2, 3);
        AtomicInteger vetoed = new AtomicInteger();
        AtomicReference<Double> amount = new AtomicReference<>();
        Consumer<LivingIncomingDamageEvent> mod = event -> event.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, true, LivingIncomingDamageEvent.class, mod);
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .damage()
                        .subscribe(
                                (EntityDamage event) -> {
                                    if (event.vetoed()) {
                                        vetoed.incrementAndGet();
                                    }
                                    amount.set(event.amount());
                                    event.cancelled(false);
                                    event.amount(100.0);
                                },
                                () -> true);
        try {
            float before = pig.getHealth();
            boolean hurt = pig.hurt(helper.getLevel().damageSources().generic(), 4.0F);
            require(helper, vetoed.get() == 1, "the plugin saw the vetoed hit");
            require(helper, !hurt && pig.getHealth() == before, "the hit stayed cancelled");
        } finally {
            subscription.close();
            NeoForge.EVENT_BUS.unregister(mod);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModDeniedPickupReachesNoPlugin(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        ItemEntity item =
                new ItemEntity(
                        helper.getLevel(),
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        new ItemStack(Items.APPLE));
        AtomicInteger vetoed = new AtomicInteger();
        AtomicInteger fired = new AtomicInteger();
        Subscription aware =
                bridge.inventoryHooks()
                        .pickup()
                        .subscribe(
                                (ItemPickup event) -> {
                                    fired.incrementAndGet();
                                    if (event.vetoed()) {
                                        vetoed.incrementAndGet();
                                    }
                                    event.cancelled(false);
                                },
                                () -> true);
        try {
            var denied = new ItemEntityPickupEvent.Pre(player, item);
            denied.setCanPickup(TriState.FALSE);
            NeoForge.EVENT_BUS.post(denied);
            require(helper, denied.canPickup() == TriState.FALSE, "the mod's deny stands");
            // ADR-028 row 18: a refused pickup is retried every tick, so it is never relayed.
            require(helper, fired.get() == 0, "no plugin ran for a denied pickup: " + fired.get());
            // Not denied: the plugin runs and the payload is not vetoed.
            var open = new ItemEntityPickupEvent.Pre(player, item);
            NeoForge.EVENT_BUS.post(open);
            require(helper, fired.get() == 1 && vetoed.get() == 0, "an open pickup reaches it");
        } finally {
            aware.close();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static void rightClick(ServerPlayer player, BlockPos pos, ItemStack stack) {
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
        player.gameMode.useItemOn(
                player,
                player.serverLevel(),
                stack,
                net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(
                        net.minecraft.world.phys.Vec3.atCenterOf(pos),
                        net.minecraft.core.Direction.UP,
                        pos,
                        false));
    }

    @GameTest(template = "empty")
    public static void aModCancelledRightClickIsVetoedForAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos stone = spot(helper, 14, 1);
        helper.getLevel().setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(stone.above(), Blocks.AIR.defaultBlockState(), 3);
        AtomicInteger aware = new AtomicInteger();
        AtomicInteger vetoed = new AtomicInteger();
        AtomicInteger plain = new AtomicInteger();
        Consumer<net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock>
                mod = event -> event.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL,
                true,
                net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock
                        .class,
                mod);
        var hook = bridge.blocks().gameplay().interact();
        Subscription awareSub =
                hook.subscribe(
                        (dev.brms.eris.bridge.PlayerInteract event) -> {
                            aware.incrementAndGet();
                            if (event.vetoed()) {
                                vetoed.incrementAndGet();
                            }
                            // Tries to re-enable both halves.
                            event.useBlock(true);
                            event.useItem(true);
                        },
                        () -> true);
        Subscription plainSub = hook.subscribe(event -> plain.incrementAndGet());
        try {
            ItemStack log = new ItemStack(Items.OAK_LOG, 4);
            rightClick(player, stone, log);
            require(helper, aware.get() == 1 && vetoed.get() == 1, "aware plugin saw the veto");
            require(helper, plain.get() == 0, "a plain subscriber is not called: " + plain.get());
            require(
                    helper,
                    helper.getLevel().getBlockState(stone.above()).isAir(),
                    "the interaction stayed cancelled: nothing was placed");
            require(helper, player.getMainHandItem().getCount() == 4, "the stack is untouched");
        } finally {
            awareSub.close();
            plainSub.close();
            NeoForge.EVENT_BUS.unregister(mod);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aDeniedPickupReachesNeitherAPlainNorAnAwareHandler(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        ItemEntity item =
                new ItemEntity(
                        helper.getLevel(),
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        new ItemStack(Items.APPLE));
        AtomicInteger awareCalls = new AtomicInteger();
        AtomicInteger plain = new AtomicInteger();
        var hook = bridge.inventoryHooks().pickup();
        Subscription aware =
                hook.subscribe((ItemPickup event) -> awareCalls.incrementAndGet(), () -> true);
        Subscription plainSub = hook.subscribe(event -> plain.incrementAndGet());
        try {
            var denied = new ItemEntityPickupEvent.Pre(player, item);
            denied.setCanPickup(TriState.FALSE);
            NeoForge.EVENT_BUS.post(denied);
            require(helper, awareCalls.get() == 0, "the aware handler is not called either");
            require(helper, plain.get() == 0, "the plain handler is not called: " + plain.get());
            NeoForge.EVENT_BUS.post(new ItemEntityPickupEvent.Pre(player, item));
            require(
                    helper,
                    plain.get() == 1 && awareCalls.get() == 1,
                    "an open pickup reaches both");
        } finally {
            aware.close();
            plainSub.close();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    // --- One test per "receive cancelled" row of ADR-028 ---------------------------------------

    /**
     * Runs one "receive cancelled" row: a mod cancels the NeoForge event at NORMAL, a cancel-aware
     * plugin sees a vetoed payload and tries to undo it, a plain plugin is not called, and the game
     * action stays cancelled.
     *
     * @param blocked performs the action and answers true when the game action was refused
     */
    private static <E extends Vetoable, N extends Event & ICancellableEvent> void vetoRow(
            GameTestHelper helper,
            HookPoint<E> hook,
            Class<N> type,
            Consumer<E> tamper,
            BooleanSupplier blocked) {
        AtomicInteger aware = new AtomicInteger();
        AtomicInteger vetoed = new AtomicInteger();
        AtomicInteger plain = new AtomicInteger();
        Consumer<N> mod = event -> event.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, true, type, mod);
        Subscription awareSub =
                hook.subscribe(
                        event -> {
                            aware.incrementAndGet();
                            if (event.vetoed()) {
                                vetoed.incrementAndGet();
                            }
                            tamper.accept(event);
                        },
                        () -> true);
        Subscription plainSub = hook.subscribe(event -> plain.incrementAndGet());
        try {
            boolean refused = blocked.getAsBoolean();
            require(helper, aware.get() == 1, "the cancel-aware plugin ran once: " + aware.get());
            require(helper, vetoed.get() == 1, "it saw a vetoed payload: " + vetoed.get());
            require(helper, plain.get() == 0, "a plain plugin is not called: " + plain.get());
            require(helper, refused, "the game action stayed cancelled");
        } finally {
            awareSub.close();
            plainSub.close();
            NeoForge.EVENT_BUS.unregister(mod);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aVetoedSpawnReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = EntityType.PIG.create(helper.getLevel());
        BlockPos at = spot(helper, 20, 1);
        pig.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        vetoRow(
                helper,
                bridge.entityHooks().spawn(),
                net.neoforged.neoforge.event.entity.EntityJoinLevelEvent.class,
                event -> event.cancelled(false),
                () -> !helper.getLevel().addFreshEntity(pig));
    }

    @GameTest(template = "empty")
    public static void aVetoedTeleportReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        var teleport =
                new net.neoforged.neoforge.event.entity.EntityTeleportEvent.TeleportCommand(
                        pig, pig.getX() + 5, pig.getY(), pig.getZ());
        vetoRow(
                helper,
                bridge.entityHooks().teleport(),
                net.neoforged.neoforge.event.entity.EntityTeleportEvent.TeleportCommand.class,
                event -> event.cancelled(false),
                () -> {
                    NeoForge.EVENT_BUS.post(teleport);
                    return teleport.isCanceled();
                });
    }

    @GameTest(template = "empty")
    public static void aVetoedChatReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        var chat =
                new net.neoforged.neoforge.event.ServerChatEvent(
                        player, "hello", net.minecraft.network.chat.Component.literal("hello"));
        try {
            vetoRow(
                    helper,
                    bridge.hooks().chat(),
                    net.neoforged.neoforge.event.ServerChatEvent.class,
                    event -> {
                        event.cancelled(false);
                        event.message("rewritten");
                    },
                    () -> {
                        NeoForge.EVENT_BUS.post(chat);
                        require(
                                helper,
                                chat.getMessage().getString().equals("hello"),
                                "the plugin's rewrite was discarded");
                        return chat.isCanceled();
                    });
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty")
    public static void aVetoedPistonMoveReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos pos = spot(helper, 21, 1);
        var piston =
                new net.neoforged.neoforge.event.level.PistonEvent.Pre(
                        helper.getLevel(),
                        pos,
                        net.minecraft.core.Direction.UP,
                        net.neoforged.neoforge.event.level.PistonEvent.PistonMoveType.EXTEND);
        vetoRow(
                helper,
                bridge.blocks().gameplay().piston(),
                net.neoforged.neoforge.event.level.PistonEvent.Pre.class,
                event -> event.cancelled(false),
                () -> {
                    NeoForge.EVENT_BUS.post(piston);
                    return piston.isCanceled();
                });
    }

    @GameTest(template = "empty")
    public static void aVetoedTossReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        ItemEntity item =
                new ItemEntity(
                        helper.getLevel(),
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        new ItemStack(Items.APPLE));
        var toss = new net.neoforged.neoforge.event.entity.item.ItemTossEvent(item, player);
        try {
            vetoRow(
                    helper,
                    bridge.inventoryHooks().drop(),
                    net.neoforged.neoforge.event.entity.item.ItemTossEvent.class,
                    event -> event.cancelled(false),
                    () -> {
                        NeoForge.EVENT_BUS.post(toss);
                        return toss.isCanceled();
                    });
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty")
    public static void aVetoedEntityInteractReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        var interact =
                new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                        player, net.minecraft.world.InteractionHand.MAIN_HAND, pig);
        try {
            vetoRow(
                    helper,
                    bridge.blocks().gameplay().interactEntity(),
                    net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract
                            .class,
                    event -> event.cancelled(false),
                    () -> {
                        NeoForge.EVENT_BUS.post(interact);
                        return interact.isCanceled();
                    });
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty")
    public static void aVetoedEntityInteractSpecificReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        var interact =
                new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
                        .EntityInteractSpecific(
                        player,
                        net.minecraft.world.InteractionHand.MAIN_HAND,
                        pig,
                        net.minecraft.world.phys.Vec3.ZERO);
        try {
            vetoRow(
                    helper,
                    bridge.blocks().gameplay().interactEntity(),
                    net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
                            .EntityInteractSpecific.class,
                    event -> event.cancelled(false),
                    () -> {
                        NeoForge.EVENT_BUS.post(interact);
                        return interact.isCanceled();
                    });
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty")
    public static void aVetoedLeftClickBlockReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 22, 1);
        var click =
                new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock(
                        player,
                        pos,
                        net.minecraft.core.Direction.UP,
                        net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
                                .LeftClickBlock.Action.START);
        try {
            vetoRow(
                    helper,
                    bridge.blocks().gameplay().interact(),
                    net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock
                            .class,
                    event -> {
                        event.useBlock(true);
                        event.useItem(true);
                    },
                    () -> {
                        NeoForge.EVENT_BUS.post(click);
                        return click.isCanceled();
                    });
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty")
    public static void aVetoedRightClickItemReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        player.setItemInHand(
                net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE));
        var click =
                new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem(
                        player, net.minecraft.world.InteractionHand.MAIN_HAND);
        try {
            vetoRow(
                    helper,
                    bridge.blocks().gameplay().interact(),
                    net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem
                            .class,
                    event -> {
                        event.useBlock(true);
                        event.useItem(true);
                    },
                    () -> {
                        NeoForge.EVENT_BUS.post(click);
                        return click.isCanceled();
                    });
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty")
    public static void aVetoedPlaceReachesAwarePluginsOnly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos stone = spot(helper, 23, 1);
        helper.getLevel().setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(stone.above(), Blocks.AIR.defaultBlockState(), 3);
        try {
            vetoRow(
                    helper,
                    bridge.blocks().hooks().placeBlock(),
                    BlockEvent.EntityPlaceEvent.class,
                    event -> event.cancelled(false),
                    () -> {
                        rightClick(player, stone, new ItemStack(Items.OAK_LOG, 4));
                        return helper.getLevel().getBlockState(stone.above()).isAir();
                    });
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    // --- Depth cap WARN ------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void theDepthCapWarnsOncePerKind(GameTestHelper helper) {
        List<String> warnings = new ArrayList<>();
        Consumer<String> previous = BridgeReentry.warnSink;
        BridgeReentry.reset();
        BridgeReentry.warnSink = warnings::add;
        int pushed = 0;
        try {
            Object subject = new Object();
            for (long i = 0; i < BridgeReentry.MAX_BREAK_DEPTH; i++) {
                require(
                        helper,
                        BridgeReentry.enter(BridgeReentry.Kind.BLOCK_BREAK, subject, i),
                        "fills the breaks");
                pushed++;
            }
            for (long i = 100; i < 103; i++) {
                require(
                        helper,
                        !BridgeReentry.enter(BridgeReentry.Kind.BLOCK_BREAK, subject, i),
                        "past the cap is refused");
            }
            require(
                    helper,
                    warnings.equals(List.of("Bridge re-entry limit reached for block.break")),
                    "one WARN with the documented text for the first kind: " + warnings);
            // The other kinds have their own cap, which a full stack of breaks leaves alone.
            for (long i = 0; i < BridgeReentry.MAX_DEPTH; i++) {
                require(
                        helper,
                        BridgeReentry.enter(BridgeReentry.Kind.BLOCK_PLACE, subject, i),
                        "fills the rest");
                pushed++;
            }
            require(
                    helper,
                    !BridgeReentry.enter(BridgeReentry.Kind.ENTITY_DAMAGE, subject, 0L),
                    "another kind is refused past its cap");
            require(
                    helper,
                    warnings.size() == 2
                            && warnings.get(1)
                                    .equals("Bridge re-entry limit reached for entity.damage"),
                    "one more WARN for the second kind, once: " + warnings);
        } finally {
            for (int i = 0; i < pushed; i++) {
                BridgeReentry.exit();
            }
            BridgeReentry.warnSink = previous;
            BridgeReentry.reset();
        }
        require(helper, BridgeReentry.depth() == 0, "unwound");
        helper.succeed();
    }
}
