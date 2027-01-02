// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.lang.reflect.Field;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A plugin handler that kicks the player (ADR-009 amendment): the removal and the save come after
 * the action that raised the event, so the saved player data and the world agree. Every case starts
 * with a known number of items and counts them in the saved data and in the world.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class KickInHandlerGameTests {

    private static final String BATCH = "eris_kick_in_handler";
    // The tick hook is global: its listener must not meet the other tests.
    private static final String TICK_BATCH = "eris_kick_in_tick";
    private static final BlockPos FLOOR = new BlockPos(1, 1, 1);
    private static final BlockPos ABOVE = FLOOR.above();
    private static final int SETTLE = 10;

    private KickInHandlerGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromABlockInteractionLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        hold(player, Items.STONE, 5);
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .blocks()
                        .gameplay()
                        .interact()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            useOnFloor(helper, player);
        }
        int placed = helper.getBlockState(ABOVE).is(Blocks.STONE) ? 1 : 0;
        settle(helper, player, Items.STONE, placed, 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromAPlaceEventLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        hold(player, Items.STONE, 5);
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .blocks()
                        .hooks()
                        .placeBlock()
                        .subscribe((BlockPlace e) -> kickOnce(helper, player, calls))) {
            useOnFloor(helper, player);
        }
        int placed = helper.getBlockState(ABOVE).is(Blocks.STONE) ? 1 : 0;
        settle(helper, player, Items.STONE, placed, 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromAnItemInteractionLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        hold(player, Items.SNOWBALL, 5);
        int[] calls = new int[1];
        var before = present(helper, Snowball.class);
        try (Subscription s =
                bridge(helper)
                        .blocks()
                        .gameplay()
                        .interact()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            player.gameMode.useItem(
                    player,
                    helper.getLevel(),
                    player.getItemInHand(InteractionHand.MAIN_HAND),
                    InteractionHand.MAIN_HAND);
        }
        int thrown = taken(helper, Snowball.class, before);
        settle(helper, player, Items.SNOWBALL, thrown, 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromAnEntityInteractionLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        hold(player, Items.SADDLE, 1);
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, ABOVE);
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .blocks()
                        .gameplay()
                        .interactEntity()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            player.interactOn(pig, InteractionHand.MAIN_HAND);
        }
        int saddled = pig.isSaddled() ? 1 : 0;
        pig.discard();
        settle(helper, player, Items.SADDLE, saddled, 1, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromADropLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        hold(player, Items.DIAMOND, 5);
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .inventoryHooks()
                        .drop()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            player.drop(false);
        }
        settle(helper, player, Items.DIAMOND, ground(helper, Items.DIAMOND), 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromAPickupLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemEntity item = lying(helper, new ItemStack(Items.DIAMOND, 5));
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .inventoryHooks()
                        .pickup()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            item.playerTouch(player);
        }
        settle(helper, player, Items.DIAMOND, ground(helper, Items.DIAMOND), 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromAnInventoryClickLosesAndCopiesNothing(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.CHEST);
        ChestBlockEntity chest = (ChestBlockEntity) helper.getBlockEntity(FLOOR);
        chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
        ServerPlayer player = join(helper);
        player.openMenu(chest);
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .inventoryHooks()
                        .click()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            player.connection.handleContainerClick(
                    new ServerboundContainerClickPacket(
                            player.containerMenu.containerId,
                            player.containerMenu.getStateId(),
                            0,
                            0,
                            ClickType.QUICK_MOVE,
                            ItemStack.EMPTY,
                            new Int2ObjectOpenHashMap<>()));
        }
        int stored = chest.countItem(Items.DIAMOND) + ground(helper, Items.DIAMOND);
        settle(helper, player, Items.DIAMOND, stored, 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromALethalDamageLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        hold(player, Items.DIAMOND, 5);
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .blocks()
                        .gameplay()
                        .damage()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            player.hurt(player.damageSources().genericKill(), 1000);
        }
        require(helper, player.isDeadOrDying(), "the hit was not lethal");
        settle(helper, player, Items.DIAMOND, ground(helper, Items.DIAMOND), 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromADeathLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        hold(player, Items.DIAMOND, 5);
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .entityHooks()
                        .playerDeath()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            player.hurt(player.damageSources().genericKill(), 1000);
        }
        require(helper, player.isDeadOrDying(), "the hit was not lethal");
        settle(helper, player, Items.DIAMOND, ground(helper, Items.DIAMOND), 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromASnowballLaunchLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        hold(player, Items.SNOWBALL, 5);
        int[] calls = new int[1];
        var before = present(helper, Snowball.class);
        try (Subscription s = onLaunch(helper, player, calls)) {
            player.gameMode.useItem(
                    player,
                    helper.getLevel(),
                    player.getItemInHand(InteractionHand.MAIN_HAND),
                    InteractionHand.MAIN_HAND);
        }
        int thrown = taken(helper, Snowball.class, before);
        settle(helper, player, Items.SNOWBALL, thrown, 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromATridentLaunchLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemStack trident = new ItemStack(Items.TRIDENT);
        player.getInventory().selected = 0;
        player.getInventory().setItem(0, trident);
        int[] calls = new int[1];
        var before = present(helper, ThrownTrident.class);
        try (Subscription s = onLaunch(helper, player, calls)) {
            player.startUsingItem(InteractionHand.MAIN_HAND);
            trident.releaseUsing(helper.getLevel(), player, trident.getUseDuration(player) - 20);
        }
        int thrown = taken(helper, ThrownTrident.class, before);
        settle(helper, player, Items.TRIDENT, thrown, 1, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromABowShotLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] calls = new int[1];
        var before = present(helper, Arrow.class);
        try (Subscription s = onShot(helper, player, calls)) {
            shootBow(helper, player);
        }
        settle(helper, player, Items.ARROW, taken(helper, Arrow.class, before), 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromABowArrowLaunchLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] calls = new int[1];
        var before = present(helper, Arrow.class);
        try (Subscription s = onLaunch(helper, player, calls)) {
            shootBow(helper, player);
        }
        settle(helper, player, Items.ARROW, taken(helper, Arrow.class, before), 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromACrossbowShotLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemStack crossbow = new ItemStack(Items.CROSSBOW);
        crossbow.set(
                DataComponents.CHARGED_PROJECTILES,
                ChargedProjectiles.of(new ItemStack(Items.ARROW)));
        player.getInventory().selected = 0;
        player.getInventory().setItem(0, crossbow);
        int[] calls = new int[1];
        var before = present(helper, Arrow.class);
        try (Subscription s = onShot(helper, player, calls)) {
            player.gameMode.useItem(
                    player,
                    helper.getLevel(),
                    player.getItemInHand(InteractionHand.MAIN_HAND),
                    InteractionHand.MAIN_HAND);
        }
        int shot = taken(helper, Arrow.class, before);
        require(helper, calls[0] > 0, "the handler was not asked");
        helper.runAfterDelay(
                SETTLE,
                () -> {
                    require(helper, !listed(helper, player), "still listed");
                    CompoundTag data =
                            helper.getLevel()
                                    .getServer()
                                    .getPlayerList()
                                    .load(player)
                                    .orElseThrow();
                    String saved = data.getList("Inventory", Tag.TAG_COMPOUND).toString();
                    int loaded = saved.contains("minecraft:arrow") ? 1 : 0;
                    require(
                            helper,
                            loaded + shot == 1,
                            "saved " + loaded + " + world " + shot + " != 1: " + saved);
                    helper.succeed();
                });
    }

    /** What {@code /kick}, a ban or a mod does under a handler takes the same path. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDisconnectUnderAHandlerIsDeliveredAfterTheAction(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemEntity item = lying(helper, new ItemStack(Items.DIAMOND, 5));
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .inventoryHooks()
                        .pickup()
                        .subscribe(e -> {
                            if (e.player().uuid().equals(player.getUUID()) && calls[0]++ == 0) {
                                player.connection.disconnect(
                                        Component.translatable("multiplayer.disconnect.kicked"));
                            }
                        })) {
            item.playerTouch(player);
        }
        settle(helper, player, Items.DIAMOND, ground(helper, Items.DIAMOND), 5, calls);
    }

    /** With the connection still open, as on a network, nothing more is handled for the player. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKickedPlayersLaterPacketsAreDropped(GameTestHelper helper) {
        Connection open =
                new Connection(PacketFlow.SERVERBOUND) {
                    @Override
                    public void disconnect(DisconnectionDetails details) {
                        // The close of a network connection lands later, on another thread.
                    }
                };
        ServerPlayer player = join(helper, open);
        ItemEntity item = lying(helper, new ItemStack(Items.DIAMOND, 5));
        int[] calls = new int[1];
        var swing = new ServerboundSwingPacket(InteractionHand.MAIN_HAND);
        require(helper, player.connection.shouldHandleMessage(swing), "handled before");
        try (Subscription s =
                bridge(helper)
                        .inventoryHooks()
                        .pickup()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            item.playerTouch(player);
        }
        require(helper, calls[0] == 1, "kicks " + calls[0]);
        require(helper, !player.connection.shouldHandleMessage(swing), "still handled");
        open.channel().close();
        open.handleDisconnection();
        helper.succeed();
    }

    /** The game's own connection tick finishes the removal of a connection it knows. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aConnectionTheGameTicksIsRemovedByIt(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        var connections = helper.getLevel().getServer().getConnection().getConnections();
        connections.add(player.connection.getConnection());
        ItemEntity item = lying(helper, new ItemStack(Items.DIAMOND, 5));
        int[] calls = new int[1];
        int[] quits = new int[1];
        Subscription quitting = countQuits(helper, player, quits);
        try (Subscription s =
                bridge(helper)
                        .inventoryHooks()
                        .pickup()
                        .subscribe(e -> kickOnce(helper, player, calls))) {
            item.playerTouch(player);
        }
        helper.runAfterDelay(
                SETTLE,
                () -> {
                    quitting.close();
                    require(helper, quits[0] == 1, "quits " + quits[0]);
                    require(helper, !listed(helper, player), "still listed");
                    require(
                            helper,
                            !connections.contains(player.connection.getConnection()),
                            "connection left");
                    int saved = saved(helper, player, Items.DIAMOND);
                    require(helper, saved == 5, "saved " + saved);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickOutsideAnyEventStaysImmediate(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        bridge(helper).wrap(player).kick("bye");
        require(helper, !listed(helper, player), "still listed");
        helper.succeed();
    }

    /** A tick event fires between actions: there is nothing to finish. */
    @GameTest(template = "empty", batch = TICK_BATCH)
    public static void aKickFromTheTickHookStaysImmediate(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        boolean[] gone = new boolean[1];
        int[] calls = new int[1];
        Subscription ticking =
                bridge(helper)
                        .serverInfo()
                        .hooks()
                        .tickStart()
                        .subscribe(e -> {
                            if (calls[0]++ == 0) {
                                bridge(helper).wrap(player).kick("bye");
                                gone[0] = !listed(helper, player);
                            }
                        });
        helper.runAfterDelay(
                3,
                () -> {
                    ticking.close();
                    require(helper, calls[0] > 0, "no tick");
                    require(helper, gone[0], "deferred");
                    helper.succeed();
                });
    }

    /** The same for the end of the tick. */
    @GameTest(template = "empty", batch = TICK_BATCH)
    public static void aKickFromTheTickEndHookStaysImmediate(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        boolean[] gone = new boolean[1];
        int[] calls = new int[1];
        Subscription ticking =
                bridge(helper)
                        .serverInfo()
                        .hooks()
                        .tickEnd()
                        .subscribe(e -> {
                            if (calls[0]++ == 0) {
                                bridge(helper).wrap(player).kick("bye");
                                gone[0] = !listed(helper, player);
                            }
                        });
        helper.runAfterDelay(
                3,
                () -> {
                    ticking.close();
                    require(helper, calls[0] > 0, "no tick");
                    require(helper, gone[0], "deferred");
                    helper.succeed();
                });
    }

    /** A scheduled task is no event handler. */
    @GameTest(template = "empty", batch = TICK_BATCH)
    public static void aKickFromTheSchedulersTickStaysImmediate(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        boolean[] gone = new boolean[1];
        int[] calls = new int[1];
        Subscription ticking =
                bridge(helper)
                        .ticks()
                        .subscribe(() -> {
                            if (calls[0]++ == 0) {
                                bridge(helper).wrap(player).kick("bye");
                                gone[0] = !listed(helper, player);
                            }
                        });
        helper.runAfterDelay(
                3,
                () -> {
                    ticking.close();
                    require(helper, calls[0] > 0, "no tick");
                    require(helper, gone[0], "deferred");
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void twoKicksInOneActionQuitOnce(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemEntity item = lying(helper, new ItemStack(Items.DIAMOND, 5));
        int[] calls = new int[1];
        int[] quits = new int[1];
        int[] kicks = new int[1];
        Subscription quitting = countQuits(helper, player, quits);
        try (Subscription kicked =
                        bridge(helper)
                                .hooks()
                                .kick()
                                .subscribe(e -> {
                                    if (e.player().uuid().equals(player.getUUID())) {
                                        kicks[0]++;
                                    }
                                });
                Subscription s =
                        bridge(helper)
                                .inventoryHooks()
                                .pickup()
                                .subscribe(e -> {
                                    kickOnce(helper, player, calls);
                                    bridge(helper).wrap(player).kick("again");
                                })) {
            item.playerTouch(player);
        }
        helper.runAfterDelay(
                SETTLE,
                () -> {
                    quitting.close();
                    require(helper, kicks[0] == 1, "kick events " + kicks[0]);
                    require(helper, quits[0] == 1, "quits " + quits[0]);
                    require(helper, !listed(helper, player), "still listed");
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickFromTheKickEventIsStillDelivered(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] calls = new int[1];
        int[] quits = new int[1];
        Subscription quitting = countQuits(helper, player, quits);
        try (Subscription kicked =
                bridge(helper).hooks().kick().subscribe(e -> kickOnce(helper, player, calls))) {
            bridge(helper).wrap(player).kick("bye");
        }
        helper.runAfterDelay(
                SETTLE,
                () -> {
                    quitting.close();
                    require(helper, quits[0] == 1, "quits " + quits[0]);
                    require(helper, !listed(helper, player), "still listed");
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledKickInAHandlerKeepsThePlayer(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemEntity item = lying(helper, new ItemStack(Items.DIAMOND, 5));
        int[] calls = new int[1];
        try (Subscription kicked = bridge(helper).hooks().kick().subscribe(e -> e.cancelled(true));
                Subscription s =
                        bridge(helper)
                                .inventoryHooks()
                                .pickup()
                                .subscribe(e -> kickOnce(helper, player, calls))) {
            item.playerTouch(player);
        }
        helper.runAfterDelay(
                SETTLE,
                () -> {
                    require(helper, listed(helper, player), "removed");
                    require(helper, player.connection.getConnection().channel().isOpen(), "closed");
                    player.disconnect();
                    helper.getLevel().getServer().getPlayerList().remove(player);
                    helper.succeed();
                });
    }

    // --- helpers ---------------------------------------------------------------------------

    private static void shootBow(GameTestHelper helper, ServerPlayer player) {
        ItemStack bow = new ItemStack(Items.BOW);
        player.getInventory().selected = 0;
        player.getInventory().setItem(0, bow);
        player.getInventory().setItem(1, new ItemStack(Items.ARROW, 5));
        player.startUsingItem(InteractionHand.MAIN_HAND);
        bow.releaseUsing(helper.getLevel(), player, bow.getUseDuration(player) - 20);
    }

    /** What the binding raises {@code ProjectileLaunchEvent} from. */
    private static Subscription onLaunch(GameTestHelper helper, ServerPlayer player, int[] calls) {
        return bridge(helper)
                .entityHooks()
                .spawn()
                .subscribe(e -> {
                    if (e.entity() instanceof McEntity made
                            && made.handle() instanceof Projectile projectile
                            && projectile.getOwner() == player) {
                        kickOnce(helper, player, calls);
                    }
                });
    }

    private static Subscription onShot(GameTestHelper helper, ServerPlayer player, int[] calls) {
        return bridge(helper)
                .entityHooks()
                .projectiles()
                .shootBow()
                .subscribe(e -> {
                    if (e.shooter().uuid().equals(player.getUUID())) {
                        kickOnce(helper, player, calls);
                    }
                });
    }

    private static <T extends Projectile> java.util.List<T> present(
            GameTestHelper helper, Class<T> type) {
        return helper.getLevel().getEntitiesOfClass(type, around(helper));
    }

    /**
     * The projectiles that appeared during the action, removed again. Not picked by owner: a
     * removed player is nobody's owner any more.
     */
    private static <T extends Projectile> int taken(
            GameTestHelper helper, Class<T> type, java.util.List<T> before) {
        var made = present(helper, type);
        made.removeAll(before);
        made.forEach(Projectile::discard);
        return made.size();
    }

    /** A stop may leave no tick to finish a removal: plugins being stopped finishes it. */
    @GameTest(template = "empty", batch = "eris_kick_at_stop")
    public static void aKickStillWaitingIsFinishedWhenPluginsStop(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemEntity item = lying(helper, new ItemStack(Items.DIAMOND, 5));
        int[] calls = new int[1];
        int[] quits = new int[1];
        Subscription quitting = countQuits(helper, player, quits);
        try (Subscription s =
                bridge(helper)
                        .inventoryHooks()
                        .pickup()
                        .subscribe(e -> stopAndKick(helper, player, calls))) {
            restoringTheLoop(helper, () -> item.playerTouch(player));
        }
        try {
            require(helper, listed(helper, player), "removed inside the action");
            KickDelivery.stopping(helper.getLevel().getServer());
            require(helper, !listed(helper, player), "still listed");
            require(helper, quits[0] == 1, "quits " + quits[0]);
            int saved = saved(helper, player, Items.DIAMOND);
            require(helper, saved == 5, "saved " + saved);
        } finally {
            KickDelivery.starting();
            quitting.close();
        }
        helper.succeed();
    }

    /** An Error of a mod's logout listener for one player does not keep the others. */
    @GameTest(template = "empty", batch = "eris_kick_at_stop_error")
    public static void aFailingLogoutListenerDoesNotStopTheDrain(GameTestHelper helper) {
        ServerPlayer failing = join(helper);
        ServerPlayer other = join(helper);
        Consumer<PlayerEvent.PlayerLoggedOutEvent> broken =
                event -> {
                    if (event.getEntity() == failing) {
                        throw new AssertionError("a mod's logout listener");
                    }
                };
        NeoForge.EVENT_BUS.addListener(broken);
        try {
            kickDuringAStop(helper, failing);
            kickDuringAStop(helper, other);
            KickDelivery.stopping(helper.getLevel().getServer());
            require(helper, !listed(helper, other), "the other player is still listed");
            require(helper, listed(helper, failing), "the listener did not throw");
        } finally {
            KickDelivery.starting();
            NeoForge.EVENT_BUS.unregister(broken);
            if (listed(helper, failing)) {
                helper.getLevel().getServer().getPlayerList().remove(failing);
            }
        }
        helper.succeed();
    }

    /**
     * A channel whose close never completes, as with a blocked network thread: the stop goes on and
     * leaves the player to the server's own stop.
     */
    @GameTest(template = "empty", batch = "eris_kick_at_stop_stuck")
    public static void aConnectionThatDoesNotCloseDoesNotHangTheStop(GameTestHelper helper) {
        Connection open =
                new Connection(PacketFlow.SERVERBOUND) {
                    @Override
                    public void disconnect(DisconnectionDetails details) {
                        // Stays open.
                    }
                };
        ServerPlayer player = join(helper, open);
        ChannelOutboundHandlerAdapter stuck =
                new ChannelOutboundHandlerAdapter() {
                    @Override
                    public void close(ChannelHandlerContext context, ChannelPromise promise) {
                        // Never completes the promise.
                    }
                };
        open.channel().pipeline().addFirst(stuck);
        try {
            kickDuringAStop(helper, player);
            long before = System.nanoTime();
            KickDelivery.stopping(helper.getLevel().getServer());
            long millis = (System.nanoTime() - before) / 1_000_000;
            require(helper, millis >= 900 && millis < 5_000, "waited " + millis + " ms");
            require(helper, listed(helper, player), "removed with its connection open");
        } finally {
            KickDelivery.starting();
            open.channel().pipeline().remove(stuck);
            open.channel().close();
            open.handleDisconnection();
            if (listed(helper, player)) {
                helper.getLevel().getServer().getPlayerList().remove(player);
            }
        }
        helper.succeed();
    }

    private static void kickDuringAStop(GameTestHelper helper, ServerPlayer player) {
        ItemEntity item = lying(helper, new ItemStack(Items.DIAMOND, 5));
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .inventoryHooks()
                        .pickup()
                        .subscribe(e -> stopAndKick(helper, player, calls))) {
            restoringTheLoop(helper, () -> item.playerTouch(player));
        }
        require(helper, listed(helper, player), "removed inside the action");
    }

    // ADR-072: a handler that stops the server clears the running flag; the tick goes on.

    @GameTest(template = "empty", batch = BATCH)
    public static void aStopAndKickFromAPickupLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemEntity item = lying(helper, new ItemStack(Items.DIAMOND, 5));
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .inventoryHooks()
                        .pickup()
                        .subscribe(e -> stopAndKick(helper, player, calls))) {
            restoringTheLoop(helper, () -> item.playerTouch(player));
        }
        settle(helper, player, Items.DIAMOND, ground(helper, Items.DIAMOND), 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aStopAndKickFromAPlaceEventLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        hold(player, Items.STONE, 5);
        int[] calls = new int[1];
        try (Subscription s =
                bridge(helper)
                        .blocks()
                        .hooks()
                        .placeBlock()
                        .subscribe((BlockPlace e) -> stopAndKick(helper, player, calls))) {
            restoringTheLoop(helper, () -> useOnFloor(helper, player));
        }
        int placed = helper.getBlockState(ABOVE).is(Blocks.STONE) ? 1 : 0;
        settle(helper, player, Items.STONE, placed, 5, calls);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aStopAndKickFromATridentLaunchLosesAndCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemStack trident = new ItemStack(Items.TRIDENT);
        player.getInventory().selected = 0;
        player.getInventory().setItem(0, trident);
        int[] calls = new int[1];
        var before = present(helper, ThrownTrident.class);
        try (Subscription s =
                bridge(helper)
                        .entityHooks()
                        .spawn()
                        .subscribe(e -> {
                            if (e.entity() instanceof McEntity made
                                    && made.handle() instanceof Projectile projectile
                                    && projectile.getOwner() == player) {
                                stopAndKick(helper, player, calls);
                            }
                        })) {
            restoringTheLoop(
                    helper,
                    () -> {
                        player.startUsingItem(InteractionHand.MAIN_HAND);
                        trident.releaseUsing(
                                helper.getLevel(), player, trident.getUseDuration(player) - 20);
                    });
        }
        int thrown = taken(helper, ThrownTrident.class, before);
        settle(helper, player, Items.TRIDENT, thrown, 1, calls);
    }

    private static void stopAndKick(GameTestHelper helper, ServerPlayer player, int[] calls) {
        if (calls[0] == 0) {
            bridge(helper).serverInfo().stop();
        }
        kickOnce(helper, player, calls);
    }

    /** Runs {@code action} and sets the running flag again before the loop reads it. */
    private static void restoringTheLoop(GameTestHelper helper, Runnable action) {
        MinecraftServer server = helper.getLevel().getServer();
        try {
            Field running = MinecraftServer.class.getDeclaredField("running");
            running.setAccessible(true);
            try {
                action.run();
            } finally {
                running.setBoolean(server, true);
            }
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void kickOnce(GameTestHelper helper, ServerPlayer player, int[] calls) {
        if (calls[0]++ == 0) {
            bridge(helper).wrap(player).kick("bye");
        }
    }

    /** After the removal: the saved data plus what the world holds is what there was. */
    private static void settle(
            GameTestHelper helper,
            ServerPlayer player,
            Item item,
            int inWorld,
            int total,
            int[] calls) {
        require(helper, calls[0] > 0, "the handler was not asked");
        helper.runAfterDelay(
                SETTLE,
                () -> {
                    require(helper, !listed(helper, player), "still listed");
                    int saved = saved(helper, player, item);
                    ground(helper).forEach(ItemEntity::discard);
                    require(
                            helper,
                            saved + inWorld == total,
                            "saved " + saved + " + world " + inWorld + " != " + total);
                    helper.succeed();
                });
    }

    private static Subscription countQuits(
            GameTestHelper helper, ServerPlayer player, int[] quits) {
        return bridge(helper)
                .hooks()
                .quit()
                .subscribe(e -> {
                    if (e.player().uuid().equals(player.getUUID())) {
                        quits[0]++;
                    }
                });
    }

    private static void useOnFloor(GameTestHelper helper, ServerPlayer player) {
        helper.setBlock(FLOOR, Blocks.OBSIDIAN);
        helper.setBlock(ABOVE, Blocks.AIR);
        // Out of the way of the block to be placed.
        player.moveTo(Vec3.atCenterOf(helper.absolutePos(ABOVE.east(2))));
        BlockPos floor = helper.absolutePos(FLOOR);
        player.gameMode.useItemOn(
                player,
                helper.getLevel(),
                player.getItemInHand(InteractionHand.MAIN_HAND),
                InteractionHand.MAIN_HAND,
                new BlockHitResult(
                        Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
    }

    private static void hold(ServerPlayer player, Item item, int count) {
        player.getInventory().selected = 0;
        player.getInventory().setItem(0, new ItemStack(item, count));
    }

    private static ItemEntity lying(GameTestHelper helper, ItemStack stack) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(ABOVE));
        ItemEntity item = new ItemEntity(helper.getLevel(), at.x, at.y, at.z, stack, 0, 0, 0);
        item.setNoPickUpDelay();
        item.setNoGravity(true);
        helper.getLevel().addFreshEntity(item);
        return item;
    }

    private static AABB around(GameTestHelper helper) {
        return new AABB(helper.absolutePos(ABOVE)).inflate(4);
    }

    private static java.util.List<ItemEntity> ground(GameTestHelper helper) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, around(helper));
    }

    private static int ground(GameTestHelper helper, Item item) {
        return ground(helper).stream()
                .filter(e -> e.getItem().is(item))
                .mapToInt(e -> e.getItem().getCount())
                .sum();
    }

    private static boolean listed(GameTestHelper helper, ServerPlayer player) {
        return helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID()) != null;
    }

    private static int saved(GameTestHelper helper, ServerPlayer player, Item item) {
        CompoundTag data = helper.getLevel().getServer().getPlayerList().load(player).orElseThrow();
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
        int count = 0;
        for (Tag tag : data.getList("Inventory", Tag.TAG_COMPOUND)) {
            CompoundTag stack = (CompoundTag) tag;
            if (stack.getString("id").equals(id)) {
                count += stack.getInt("count");
            }
        }
        return count;
    }

    private static ServerPlayer join(GameTestHelper helper) {
        return join(helper, new Connection(PacketFlow.SERVERBOUND));
    }

    private static ServerPlayer join(GameTestHelper helper, Connection connection) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-k-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.moveTo(Vec3.atCenterOf(helper.absolutePos(ABOVE)));
        return player;
    }

    private static void require(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("no bridge");
        }
        return bridge;
    }
}
