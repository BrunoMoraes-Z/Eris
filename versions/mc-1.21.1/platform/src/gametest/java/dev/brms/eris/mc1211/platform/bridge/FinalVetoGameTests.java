// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.EntityDamage;
import dev.brms.eris.bridge.EntityInteract;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.ExplosionBlocks;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.PistonMove;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerInteract;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of ADR-031: a plugin's cancel is final against every NeoForge listener that runs
 * after the bridge. The fixture mod is a listener at {@code LOWEST} with {@code receiveCanceled}
 * that clears the cancel. Each wrapped row is exercised through the real NeoForge hook method, with
 * the plugin cancelling, with the fixture registered after the bridge's own listener, and with the
 * veto switch off.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FinalVetoGameTests {

    private FinalVetoGameTests() {}

    // --- Rig ----------------------------------------------------------------------------------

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

    /** A player whose outbound packets are recorded. */
    private record Recorded(ServerPlayer player, EmbeddedChannel channel) {

        void clear() {
            channel.outboundMessages().clear();
        }

        <T> List<T> sent(Class<T> type) {
            List<T> out = new ArrayList<>();
            for (Object message : channel.outboundMessages()) {
                if (type.isInstance(message)) {
                    out.add(type.cast(message));
                }
            }
            return out;
        }
    }

    private static Recorded mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-f-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        channel.outboundMessages().clear();
        return new Recorded(player, channel);
    }

    private static void remove(GameTestHelper helper, Recorded recorded) {
        helper.getLevel().getServer().getPlayerList().remove(recorded.player());
    }

    private static BlockPos spot(GameTestHelper helper, int dx, int dz) {
        return helper.absolutePos(new BlockPos(dx, 3, dz));
    }

    /** Registers a listener and returns the call that removes it. */
    private static <N extends Event> Runnable listen(
            EventPriority priority, Class<N> type, Consumer<N> listener) {
        NeoForge.EVENT_BUS.addListener(priority, true, type, listener);
        return () -> NeoForge.EVENT_BUS.unregister(listener);
    }

    private static <N extends Event & ICancellableEvent> Runnable lowestUncancel(Class<N> type) {
        return listen(EventPriority.LOWEST, type, event -> event.setCanceled(false));
    }

    /** Which run of a row a check belongs to. */
    private enum Case {
        /** The mod was registered before the plugin; the switch is on. */
        MOD_FIRST,
        /** The mod registers after the bridge listener exists; the switch is on. */
        MOD_AFTER_BRIDGE
    }

    private static void nothing(Case ignored) {}

    /**
     * Runs one row three times: the fixture mod registered first, the fixture registered after the
     * bridge's listener exists, and the veto switch off (the mod wins, nothing is logged).
     *
     * @param subscribe installs the plugin that cancels
     * @param modListener installs the LOWEST fixture that clears the cancel
     * @param action performs the game action through the real hook method and answers true when it
     *     was refused
     */
    private static void finalRow(
            GameTestHelper helper,
            Class<?> eventClass,
            Consumer<Boolean> switchSetter,
            Supplier<Subscription> subscribe,
            Supplier<Runnable> modListener,
            BooleanSupplier action,
            Consumer<Case> afterRefused) {
        List<String> lines = new ArrayList<>();
        Consumer<String> previousSink = FinalVerdicts.fineSink;
        FinalVerdicts.reset();
        FinalVerdicts.fineSink = lines::add;
        try {
            Runnable removeMod = modListener.get();
            Subscription subscription = subscribe.get();
            try {
                require(
                        helper,
                        action.getAsBoolean(),
                        "the action was not refused despite the mod");
                require(helper, action.getAsBoolean(), "and again");
                require(
                        helper,
                        lines.size() == 1 && lines.get(0).contains(eventClass.getSimpleName()),
                        "one FINE line per event class, not per event: " + lines);
                require(
                        helper,
                        FinalVerdicts.undoneCount(eventClass) == 2,
                        "the counter saw both: " + FinalVerdicts.undoneCount(eventClass));
                require(
                        helper,
                        FinalVerdicts.pending == 0,
                        "no stale record: " + FinalVerdicts.pending);
                afterRefused.accept(Case.MOD_FIRST);
            } finally {
                subscription.close();
                removeMod.run();
            }
            Subscription early = subscribe.get();
            Runnable lateMod = modListener.get();
            try {
                require(helper, action.getAsBoolean(), "a mod registered later cannot win");
                afterRefused.accept(Case.MOD_AFTER_BRIDGE);
            } finally {
                lateMod.run();
                early.close();
            }
            lines.clear();
            switchSetter.accept(false);
            Runnable offMod = modListener.get();
            Subscription off = subscribe.get();
            try {
                require(helper, !action.getAsBoolean(), "switch off: the LOWEST mod wins");
                require(helper, lines.isEmpty(), "switch off logs nothing: " + lines);
                require(helper, FinalVerdicts.pending == 0, "switch off records nothing");
            } finally {
                off.close();
                offMod.run();
            }
        } finally {
            switchSetter.accept(true);
            FinalVerdicts.fineSink = previousSink;
            FinalVerdicts.reset();
        }
        helper.succeed();
    }

    // --- Audit --------------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void theFinalVetoMixinsApplied(GameTestHelper helper) {
        require(
                helper,
                MixinAudit.isApplied("FinalVetoCommonHooksMixin"),
                "FinalVetoCommonHooksMixin on CommonHooks");
        require(
                helper,
                MixinAudit.isApplied("FinalVetoEventHooksMixin"),
                "FinalVetoEventHooksMixin on EventHooks");
        require(
                helper,
                MixinAudit.isApplied("FinalVetoEntitySectionMixin"),
                "FinalVetoEntitySectionMixin on PersistentEntitySectionManager");
        MixinAudit.WrapCheck check = MixinAudit.lastWrapCheck();
        require(helper, check != null, "the wraps were inspected at server start");
        require(
                helper,
                check.unapplied().isEmpty(),
                "every wrap applied in our own setup: " + check.unapplied());
        require(helper, check.checked() == 21, "all 21 wraps were inspected: " + check.checked());
        helper.succeed();
    }

    // --- Rows ---------------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void blockBreakIsFinalAndTheClientKeepsItsBlockEntity(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        ServerPlayer player = recorded.player();
        BlockPos pos = spot(helper, 2, 2);
        try {
            finalRow(
                    helper,
                    BlockEvent.BreakEvent.class,
                    on -> VetoSettings.blocks = on,
                    () ->
                            bridge.blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe((BlockBreak event) -> event.cancelled(true)),
                    () -> lowestUncancel(BlockEvent.BreakEvent.class),
                    () -> {
                        helper.getLevel().setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
                        recorded.clear();
                        boolean broken = player.gameMode.destroyBlock(pos);
                        return !broken && helper.getLevel().getBlockState(pos).is(Blocks.OAK_SIGN);
                    },
                    which -> {
                        if (which == Case.MOD_FIRST) {
                            require(
                                    helper,
                                    !recorded.sent(ClientboundBlockUpdatePacket.class).isEmpty(),
                                    "NeoForge resent the block");
                            require(
                                    helper,
                                    !recorded.sent(ClientboundBlockEntityDataPacket.class)
                                            .isEmpty(),
                                    "Eris resent the block entity data");
                        }
                    });
        } finally {
            remove(helper, recorded);
        }
    }

    @GameTest(template = "empty")
    public static void blockDropsStayCancelledAndEmpty(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        ServerPlayer player = recorded.player();
        BlockPos pos = spot(helper, 2, 2);
        AABB around = new AABB(pos).inflate(2);
        try {
            finalRow(
                    helper,
                    BlockDropsEvent.class,
                    on -> VetoSettings.blocks = on,
                    () ->
                            bridge.blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe((BlockBreak event) -> event.dropItems(false)),
                    () -> lowestUncancel(BlockDropsEvent.class),
                    () -> {
                        helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
                        helper.getLevel()
                                .getEntitiesOfClass(ItemEntity.class, around)
                                .forEach(ItemEntity::discard);
                        player.gameMode.destroyBlock(pos);
                        return helper.getLevel()
                                .getEntitiesOfClass(ItemEntity.class, around)
                                .isEmpty();
                    },
                    FinalVetoGameTests::nothing);
        } finally {
            remove(helper, recorded);
        }
    }

    private static boolean place(GameTestHelper helper, ServerPlayer player, BlockPos stone) {
        helper.getLevel().setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(stone.above(), Blocks.AIR.defaultBlockState(), 3);
        ItemStack logs = new ItemStack(Items.OAK_LOG, 4);
        player.setItemInHand(InteractionHand.MAIN_HAND, logs);
        player.gameMode.useItemOn(
                player,
                player.serverLevel(),
                logs,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(stone), Direction.UP, stone, false));
        return helper.getLevel().getBlockState(stone.above()).isAir();
    }

    @GameTest(template = "empty")
    public static void blockPlaceIsFinalAndTheHeldStackIsResent(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        BlockPos stone = spot(helper, 3, 2);
        try {
            finalRow(
                    helper,
                    BlockEvent.EntityPlaceEvent.class,
                    on -> VetoSettings.blocks = on,
                    () ->
                            bridge.blocks()
                                    .hooks()
                                    .placeBlock()
                                    .subscribe((BlockPlace event) -> event.cancelled(true)),
                    () -> lowestUncancel(BlockEvent.EntityPlaceEvent.class),
                    () -> {
                        recorded.clear();
                        return place(helper, recorded.player(), stone);
                    },
                    which -> {
                        if (which == Case.MOD_FIRST) {
                            require(
                                    helper,
                                    !recorded.sent(ClientboundContainerSetContentPacket.class)
                                            .isEmpty(),
                                    "the held stack was resent");
                        }
                    });
        } finally {
            remove(helper, recorded);
        }
    }

    @GameTest(template = "empty")
    public static void entitySpawnIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos at = spot(helper, 4, 4);
        finalRow(
                helper,
                EntityJoinLevelEvent.class,
                on -> VetoSettings.entities = on,
                () ->
                        bridge.entityHooks()
                                .spawn()
                                .subscribe((EntitySpawn event) -> event.cancelled(true)),
                () -> lowestUncancel(EntityJoinLevelEvent.class),
                () -> {
                    var pig = EntityType.PIG.create(helper.getLevel());
                    pig.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                    boolean added = helper.getLevel().addFreshEntity(pig);
                    if (added) {
                        pig.discard();
                    }
                    return !added;
                },
                FinalVetoGameTests::nothing);
    }

    @GameTest(template = "empty")
    public static void nonPlayerTeleportIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        finalRow(
                helper,
                EntityTeleportEvent.TeleportCommand.class,
                on -> VetoSettings.entities = on,
                () ->
                        bridge.entityHooks()
                                .teleport()
                                .subscribe((EntityTeleport event) -> event.cancelled(true)),
                () -> lowestUncancel(EntityTeleportEvent.class),
                () ->
                        EventHooks.onEntityTeleportCommand(
                                        pig, pig.getX() + 3, pig.getY(), pig.getZ())
                                .isCanceled(),
                FinalVetoGameTests::nothing);
    }

    @GameTest(template = "empty")
    public static void chatIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        try {
            finalRow(
                    helper,
                    ServerChatEvent.class,
                    on -> VetoSettings.chat = on,
                    () ->
                            bridge.hooks()
                                    .chat()
                                    .subscribe((PlayerChat event) -> event.cancelled(true)),
                    () -> lowestUncancel(ServerChatEvent.class),
                    () ->
                            CommonHooks.onServerChatSubmittedEvent(
                                            recorded.player(), "hello", Component.literal("hello"))
                                    == null,
                    FinalVetoGameTests::nothing);
        } finally {
            remove(helper, recorded);
        }
    }

    @GameTest(template = "empty")
    public static void rightClickBlockCancelIsFinalAndTheClientIsResynced(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        ServerPlayer player = recorded.player();
        BlockPos stone = spot(helper, 5, 2);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(stone), Direction.UP, stone, false);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_LOG, 4));
        try {
            finalRow(
                    helper,
                    PlayerInteractEvent.RightClickBlock.class,
                    on -> VetoSettings.interact = on,
                    () ->
                            bridge.blocks()
                                    .gameplay()
                                    .interact()
                                    .subscribe((PlayerInteract event) -> {
                                        event.useBlock(false);
                                        event.useItem(false);
                                    }),
                    () -> lowestUncancel(PlayerInteractEvent.RightClickBlock.class),
                    () -> {
                        recorded.clear();
                        return CommonHooks.onRightClickBlock(
                                        player, InteractionHand.MAIN_HAND, stone, hit)
                                .isCanceled();
                    },
                    which -> {
                        if (which == Case.MOD_FIRST) {
                            List<BlockPos> updated = new ArrayList<>();
                            recorded.sent(ClientboundBlockUpdatePacket.class)
                                    .forEach(p -> updated.add(p.getPos()));
                            require(
                                    helper,
                                    updated.contains(stone) && updated.contains(stone.above()),
                                    "the clicked and the adjacent block were resent: " + updated);
                            require(
                                    helper,
                                    !recorded.sent(ClientboundContainerSetContentPacket.class)
                                            .isEmpty(),
                                    "the held stack was resent");
                        }
                    });
        } finally {
            remove(helper, recorded);
        }
    }

    @GameTest(template = "empty")
    public static void aDeniedUseBlockIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        BlockPos stone = spot(helper, 6, 2);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(stone), Direction.UP, stone, false);
        Runnable mod =
                listen(
                        EventPriority.LOWEST,
                        PlayerInteractEvent.RightClickBlock.class,
                        event -> event.setUseBlock(TriState.TRUE));
        Subscription deny =
                bridge.blocks()
                        .gameplay()
                        .interact()
                        .subscribe((PlayerInteract event) -> event.useBlock(false));
        try {
            var click =
                    CommonHooks.onRightClickBlock(
                            recorded.player(), InteractionHand.MAIN_HAND, stone, hit);
            require(helper, !click.isCanceled(), "only the block half was denied");
            require(
                    helper,
                    click.getUseBlock() == TriState.FALSE,
                    "the deny of useBlock survived the mod's TRUE: " + click.getUseBlock());
        } finally {
            deny.close();
            mod.run();
            remove(helper, recorded);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void leftClickBlockCancelIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        BlockPos stone = spot(helper, 7, 2);
        try {
            finalRow(
                    helper,
                    PlayerInteractEvent.LeftClickBlock.class,
                    on -> VetoSettings.interact = on,
                    () ->
                            bridge.blocks()
                                    .gameplay()
                                    .interact()
                                    .subscribe((PlayerInteract event) -> {
                                        event.useBlock(false);
                                        event.useItem(false);
                                    }),
                    () -> lowestUncancel(PlayerInteractEvent.LeftClickBlock.class),
                    () ->
                            CommonHooks.onLeftClickBlock(
                                            recorded.player(),
                                            stone,
                                            Direction.UP,
                                            ServerboundPlayerActionPacket.Action
                                                    .START_DESTROY_BLOCK)
                                    .isCanceled(),
                    FinalVetoGameTests::nothing);
        } finally {
            remove(helper, recorded);
        }
    }

    @GameTest(template = "empty")
    public static void rightClickItemCancelIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        recorded.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE));
        try {
            finalRow(
                    helper,
                    PlayerInteractEvent.RightClickItem.class,
                    on -> VetoSettings.interact = on,
                    () ->
                            bridge.blocks()
                                    .gameplay()
                                    .interact()
                                    .subscribe((PlayerInteract event) -> event.useItem(false)),
                    () -> lowestUncancel(PlayerInteractEvent.RightClickItem.class),
                    () ->
                            CommonHooks.onItemRightClick(
                                            recorded.player(), InteractionHand.MAIN_HAND)
                                    != null,
                    FinalVetoGameTests::nothing);
        } finally {
            remove(helper, recorded);
        }
    }

    @GameTest(template = "empty")
    public static void entityInteractIsFinalAndTheEntityIsResynced(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        pig.setBaby(true);
        try {
            finalRow(
                    helper,
                    PlayerInteractEvent.EntityInteract.class,
                    on -> VetoSettings.interact = on,
                    () ->
                            bridge.blocks()
                                    .gameplay()
                                    .interactEntity()
                                    .subscribe((EntityInteract event) -> event.cancelled(true)),
                    () -> lowestUncancel(PlayerInteractEvent.EntityInteract.class),
                    () -> {
                        recorded.clear();
                        return CommonHooks.onInteractEntity(
                                        recorded.player(), pig, InteractionHand.MAIN_HAND)
                                != null;
                    },
                    which -> {
                        if (which == Case.MOD_FIRST) {
                            require(
                                    helper,
                                    !recorded.sent(ClientboundSetEntityDataPacket.class).isEmpty(),
                                    "the entity data was resent");
                            require(
                                    helper,
                                    !recorded.sent(ClientboundContainerSetContentPacket.class)
                                            .isEmpty(),
                                    "the held stack was resent");
                        }
                    });
        } finally {
            remove(helper, recorded);
        }
    }

    @GameTest(template = "empty")
    public static void entityInteractAtIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        try {
            finalRow(
                    helper,
                    PlayerInteractEvent.EntityInteractSpecific.class,
                    on -> VetoSettings.interact = on,
                    () ->
                            bridge.blocks()
                                    .gameplay()
                                    .interactEntity()
                                    .subscribe((EntityInteract event) -> event.cancelled(true)),
                    () -> lowestUncancel(PlayerInteractEvent.EntityInteractSpecific.class),
                    () ->
                            CommonHooks.onInteractEntityAt(
                                            recorded.player(),
                                            pig,
                                            Vec3.ZERO,
                                            InteractionHand.MAIN_HAND)
                                    != null,
                    FinalVetoGameTests::nothing);
        } finally {
            remove(helper, recorded);
        }
    }

    @GameTest(template = "empty")
    public static void damageCancelIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 3, 2, 3);
        finalRow(
                helper,
                LivingIncomingDamageEvent.class,
                on -> VetoSettings.entities = on,
                () ->
                        bridge.blocks()
                                .gameplay()
                                .damage()
                                .subscribe((EntityDamage event) -> event.cancelled(true)),
                () -> lowestUncancel(LivingIncomingDamageEvent.class),
                () -> {
                    pig.setHealth(pig.getMaxHealth());
                    float before = pig.getHealth();
                    pig.hurt(helper.getLevel().damageSources().generic(), 1.0F);
                    boolean refused = pig.getHealth() == before;
                    pig.setHealth(pig.getMaxHealth());
                    return refused;
                },
                FinalVetoGameTests::nothing);
    }

    @GameTest(template = "empty")
    public static void aDamageAmountEditIsNotFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 3, 2, 3);
        pig.setHealth(pig.getMaxHealth());
        Runnable mod =
                listen(
                        EventPriority.LOWEST,
                        LivingIncomingDamageEvent.class,
                        event -> event.setAmount(2.0F));
        Subscription plugin =
                bridge.blocks()
                        .gameplay()
                        .damage()
                        .subscribe((EntityDamage event) -> event.amount(8.0));
        try {
            float before = pig.getHealth();
            pig.hurt(helper.getLevel().damageSources().generic(), 1.0F);
            require(
                    helper,
                    Math.abs((before - pig.getHealth()) - 2.0F) < 0.01F,
                    "the mod's later amount took effect: lost " + (before - pig.getHealth()));
        } finally {
            plugin.close();
            mod.run();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aChatEditIsNotFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        Runnable mod =
                listen(
                        EventPriority.LOWEST,
                        ServerChatEvent.class,
                        event -> event.setMessage(Component.literal("from the mod")));
        Subscription plugin =
                bridge.hooks().chat().subscribe((PlayerChat event) -> event.message("from plugin"));
        try {
            Component result =
                    CommonHooks.onServerChatSubmittedEvent(
                            recorded.player(), "hello", Component.literal("hello"));
            require(
                    helper,
                    result != null && result.getString().equals("from the mod"),
                    "the mod's later text took effect: " + result);
        } finally {
            plugin.close();
            mod.run();
            remove(helper, recorded);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void pistonCancelIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos pos = spot(helper, 8, 2);
        finalRow(
                helper,
                PistonEvent.Pre.class,
                on -> VetoSettings.blocks = on,
                () ->
                        bridge.blocks()
                                .gameplay()
                                .piston()
                                .subscribe((PistonMove event) -> event.cancelled(true)),
                () -> lowestUncancel(PistonEvent.Pre.class),
                () -> EventHooks.onPistonMovePre(helper.getLevel(), pos, Direction.UP, true),
                FinalVetoGameTests::nothing);
    }

    @GameTest(template = "empty")
    public static void anEmptiedExplosionStaysEmpty(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos centre = spot(helper, 4, 8);
        BlockPos dirt = centre.east();
        finalRow(
                helper,
                ExplosionEvent.Detonate.class,
                on -> VetoSettings.world = on,
                () ->
                        bridge.blocks()
                                .gameplay()
                                .explosion()
                                .subscribe((ExplosionBlocks event) -> event.cancelled(true)),
                () ->
                        listen(
                                EventPriority.LOWEST,
                                ExplosionEvent.Detonate.class,
                                event -> {
                                    // The mod puts the block back on the list.
                                    if (event.getAffectedBlocks().isEmpty()) {
                                        event.getAffectedBlocks().add(dirt);
                                    }
                                }),
                () -> {
                    helper.getLevel().setBlock(centre, Blocks.AIR.defaultBlockState(), 3);
                    helper.getLevel().setBlock(dirt, Blocks.DIRT.defaultBlockState(), 3);
                    helper.getLevel()
                            .explode(
                                    null,
                                    centre.getX() + 0.5,
                                    centre.getY() + 0.5,
                                    centre.getZ() + 0.5,
                                    4.0F,
                                    Level.ExplosionInteraction.TNT);
                    return helper.getLevel().getBlockState(dirt).is(Blocks.DIRT);
                },
                FinalVetoGameTests::nothing);
    }

    private static void holdApple(ServerPlayer player) {
        player.getInventory().clearContent();
        player.getInventory().setItem(player.getInventory().selected, new ItemStack(Items.APPLE));
    }

    @GameTest(template = "empty")
    public static void tossCancelIsFinalAndTheStackGoesBack(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        ServerPlayer player = recorded.player();
        try {
            finalRow(
                    helper,
                    ItemTossEvent.class,
                    on -> VetoSettings.inventory = on,
                    () ->
                            bridge.inventoryHooks()
                                    .drop()
                                    .subscribe((ItemDrop event) -> event.cancelled(true)),
                    () -> lowestUncancel(ItemTossEvent.class),
                    () -> {
                        holdApple(player);
                        AABB near = player.getBoundingBox().inflate(4);
                        helper.getLevel()
                                .getEntitiesOfClass(ItemEntity.class, near)
                                .forEach(ItemEntity::discard);
                        player.drop(false);
                        boolean dropped =
                                !helper.getLevel()
                                        .getEntitiesOfClass(ItemEntity.class, near)
                                        .isEmpty();
                        helper.getLevel()
                                .getEntitiesOfClass(ItemEntity.class, near)
                                .forEach(ItemEntity::discard);
                        return !dropped;
                    },
                    which -> {
                        if (which == Case.MOD_FIRST) {
                            require(
                                    helper,
                                    player.getInventory().getSelected().is(Items.APPLE),
                                    "the cancelled toss gave the stack back");
                        }
                    });
        } finally {
            remove(helper, recorded);
        }
    }

    @GameTest(template = "empty")
    public static void aCancelledTossReturnsTheStackWhateverTheSwitchSays(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        ServerPlayer player = recorded.player();
        holdApple(player);
        VetoSettings.inventory = false;
        Subscription plugin =
                bridge.inventoryHooks().drop().subscribe((ItemDrop event) -> event.cancelled(true));
        try {
            player.drop(false);
            require(
                    helper,
                    player.getInventory().getSelected().is(Items.APPLE),
                    "the stack is back with the switch off");
        } finally {
            plugin.close();
            VetoSettings.inventory = true;
            remove(helper, recorded);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModOnlyCancelledTossKeepsNeoForgesBehaviour(GameTestHelper helper) {
        // Direct posts of earlier tests may have left records of this tick behind.
        FinalVerdicts.reset();
        Recorded recorded = mockPlayer(helper);
        ServerPlayer player = recorded.player();
        holdApple(player);
        Runnable mod = listen(EventPriority.NORMAL, ItemTossEvent.class, e -> e.setCanceled(true));
        try {
            player.drop(false);
            require(
                    helper,
                    player.getInventory().getSelected().isEmpty(),
                    "with no plugin cancel nothing is given back (official NeoForge)");
            require(helper, FinalVerdicts.pending == 0, "no record");
        } finally {
            mod.run();
            remove(helper, recorded);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void pickupDenyIsFinal(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        ServerPlayer player = recorded.player();
        ItemEntity item =
                new ItemEntity(
                        helper.getLevel(),
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        new ItemStack(Items.APPLE));
        try {
            finalRow(
                    helper,
                    ItemEntityPickupEvent.Pre.class,
                    on -> VetoSettings.inventory = on,
                    () ->
                            bridge.inventoryHooks()
                                    .pickup()
                                    .subscribe((ItemPickup event) -> event.cancelled(true)),
                    () ->
                            listen(
                                    EventPriority.LOWEST,
                                    ItemEntityPickupEvent.Pre.class,
                                    event -> event.setCanPickup(TriState.TRUE)),
                    () -> EventHooks.fireItemPickupPre(item, player).canPickup() == TriState.FALSE,
                    FinalVetoGameTests::nothing);
        } finally {
            remove(helper, recorded);
        }
    }

    // --- Cross-cutting ------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void aModCancelPlusAPluginAllowStaysCancelled(GameTestHelper helper) {
        // Direct posts of earlier tests may have left records of this tick behind.
        FinalVerdicts.reset();
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        BlockPos pos = spot(helper, 9, 9);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        Runnable mod =
                listen(
                        EventPriority.NORMAL,
                        BlockEvent.BreakEvent.class,
                        event -> event.setCanceled(true));
        Subscription plugin =
                bridge.blocks()
                        .hooks()
                        .breakBlock()
                        .subscribe((BlockBreak event) -> event.cancelled(false), () -> true);
        try {
            require(helper, !recorded.player().gameMode.destroyBlock(pos), "still cancelled");
            require(helper, FinalVerdicts.pending == 0, "nothing was recorded for a veto");
        } finally {
            plugin.close();
            mod.run();
            remove(helper, recorded);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void pluginBUncancelsPluginAAndTheActionProceeds(GameTestHelper helper) {
        // Direct posts of earlier tests may have left records of this tick behind.
        FinalVerdicts.reset();
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        BlockPos pos = spot(helper, 9, 10);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        Runnable mod = lowestUncancel(BlockEvent.BreakEvent.class);
        var hook = bridge.blocks().hooks().breakBlock();
        Subscription a = hook.subscribe((BlockBreak event) -> event.cancelled(true));
        Subscription b = hook.subscribe((BlockBreak event) -> event.cancelled(false));
        try {
            require(
                    helper,
                    recorded.player().gameMode.destroyBlock(pos),
                    "B's allow was the chain result");
            require(helper, FinalVerdicts.pending == 0, "no verdict recorded for an allow");
        } finally {
            a.close();
            b.close();
            mod.run();
            remove(helper, recorded);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aNestedBreakKeepsBothVerdicts(GameTestHelper helper) {
        // Direct posts of earlier tests may have left records of this tick behind.
        FinalVerdicts.reset();
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        ServerPlayer player = recorded.player();
        BlockPos outer = spot(helper, 10, 10);
        BlockPos inner = spot(helper, 12, 10);
        helper.getLevel().setBlock(outer, Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(inner, Blocks.STONE.defaultBlockState(), 3);
        Runnable mod = lowestUncancel(BlockEvent.BreakEvent.class);
        Subscription plugin =
                bridge.blocks()
                        .hooks()
                        .breakBlock()
                        .subscribe((BlockBreak event) -> {
                            if (event.x() == outer.getX() && event.z() == outer.getZ()) {
                                // The plugin breaks a second block from inside the first.
                                player.gameMode.destroyBlock(inner);
                            } else {
                                event.cancelled(true);
                            }
                        });
        try {
            boolean broken = player.gameMode.destroyBlock(outer);
            require(helper, broken, "the outer break was allowed");
            require(
                    helper,
                    helper.getLevel().getBlockState(inner).is(Blocks.STONE),
                    "the inner break stayed cancelled over the LOWEST mod");
            require(helper, FinalVerdicts.pending == 0, "both slots were consumed");
        } finally {
            plugin.close();
            mod.run();
            remove(helper, recorded);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void withoutAPluginTheModKeepsTheLastWord(GameTestHelper helper) {
        // Direct posts of earlier tests may have left records of this tick behind.
        FinalVerdicts.reset();
        Recorded recorded = mockPlayer(helper);
        BlockPos pos = spot(helper, 9, 11);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        Runnable first =
                listen(
                        EventPriority.NORMAL,
                        BlockEvent.BreakEvent.class,
                        event -> event.setCanceled(true));
        Runnable last = lowestUncancel(BlockEvent.BreakEvent.class);
        try {
            require(
                    helper,
                    recorded.player().gameMode.destroyBlock(pos),
                    "official NeoForge: the later mod un-cancels the earlier one");
            require(helper, FinalVerdicts.pending == 0, "no record, no wrap work");
        } finally {
            first.run();
            last.run();
            remove(helper, recorded);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theRingIsIdentityKeyedBoundedAndPurgesStaleRecords(GameTestHelper helper) {
        FinalVerdicts.reset();
        long[] tick = {100};
        LongSupplier previous = FinalVerdicts.ticks;
        FinalVerdicts.ticks = () -> tick[0];
        try {
            List<Object> events = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                Object event = new Object();
                events.add(event);
                FinalVerdicts.record(event, FinalVerdicts.CANCEL);
            }
            require(helper, FinalVerdicts.pending == FinalVerdicts.SIZE, "bounded at 8");
            require(
                    helper,
                    FinalVerdicts.take(events.get(9)) == FinalVerdicts.CANCEL,
                    "the newest is kept");
            require(helper, FinalVerdicts.take(events.get(9)) == 0, "taken once");
            require(helper, FinalVerdicts.take(new Object()) == 0, "identity, not equality");
            require(helper, FinalVerdicts.pending == FinalVerdicts.SIZE - 1, "count follows");
            tick[0] = 101;
            require(helper, FinalVerdicts.take(new Object()) == 0, "a miss");
            require(helper, FinalVerdicts.pending == 0, "the stale records were purged");
            Object same = new Object();
            FinalVerdicts.record(same, FinalVerdicts.CANCEL);
            FinalVerdicts.record(same, FinalVerdicts.USE_BLOCK_DENIED);
            require(
                    helper,
                    FinalVerdicts.take(same)
                            == (FinalVerdicts.CANCEL | FinalVerdicts.USE_BLOCK_DENIED),
                    "bits merge for one event");
        } finally {
            FinalVerdicts.ticks = previous;
            FinalVerdicts.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theShutdownSummaryNamesTheClasses(GameTestHelper helper) {
        FinalVerdicts.reset();
        List<String> lines = new ArrayList<>();
        Consumer<String> previous = FinalVerdicts.fineSink;
        FinalVerdicts.fineSink = lines::add;
        try {
            FinalVerdicts.undone(BlockEvent.BreakEvent.class);
            FinalVerdicts.undone(BlockEvent.BreakEvent.class);
            FinalVerdicts.logSummary();
            require(helper, lines.size() == 2, "one class line and one summary: " + lines);
            require(
                    helper,
                    lines.get(1).contains("BreakEvent=2"),
                    "the summary counts: " + lines.get(1));
        } finally {
            FinalVerdicts.fineSink = previous;
            FinalVerdicts.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aTossCancelledByAPluginWithTheSwitchOffLosesToAModUncancel(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Recorded recorded = mockPlayer(helper);
        ServerPlayer player = recorded.player();
        holdApple(player);
        AABB near = player.getBoundingBox().inflate(4);
        helper.getLevel().getEntitiesOfClass(ItemEntity.class, near).forEach(ItemEntity::discard);
        VetoSettings.inventory = false;
        Runnable mod = lowestUncancel(ItemTossEvent.class);
        Subscription plugin =
                bridge.inventoryHooks().drop().subscribe((ItemDrop event) -> event.cancelled(true));
        try {
            player.drop(false);
            require(
                    helper,
                    !helper.getLevel().getEntitiesOfClass(ItemEntity.class, near).isEmpty(),
                    "switch off: the mod's un-cancel dropped the item");
            require(
                    helper,
                    player.getInventory().getSelected().isEmpty(),
                    "and the stack is not given back as well (no duplication)");
        } finally {
            plugin.close();
            mod.run();
            VetoSettings.inventory = true;
            helper.getLevel()
                    .getEntitiesOfClass(ItemEntity.class, near)
                    .forEach(ItemEntity::discard);
            remove(helper, recorded);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aFailedResyncWarnsOncePerClassAndTheCancelStands(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        // Never placed in the world: it has no connection, so the resync packets throw.
        ServerPlayer lone =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        new GameProfile(id, "eris-lone"),
                        net.minecraft.server.level.ClientInformation.createDefault());
        BlockPos pos = spot(helper, 11, 11);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        List<String> warnings = new ArrayList<>();
        Consumer<String> previous = FinalVetoSupport.warnSink;
        FinalVetoSupport.warnSink = warnings::add;
        FinalVetoSupport.WARNED.clear();
        FinalVerdicts.reset();
        Runnable mod = lowestUncancel(PlayerInteractEvent.RightClickBlock.class);
        Subscription plugin =
                bridge.blocks()
                        .gameplay()
                        .interact()
                        .subscribe((PlayerInteract e) -> {
                            e.useBlock(false);
                            e.useItem(false);
                        });
        try {
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
            for (int i = 0; i < 2; i++) {
                require(
                        helper,
                        CommonHooks.onRightClickBlock(lone, InteractionHand.MAIN_HAND, pos, hit)
                                .isCanceled(),
                        "the cancel stands although the resync failed");
            }
            require(
                    helper,
                    warnings.size() == 1 && warnings.get(0).contains("RightClickBlock"),
                    "one WARN per event class: " + warnings);
        } finally {
            plugin.close();
            mod.run();
            FinalVetoSupport.warnSink = previous;
            FinalVetoSupport.WARNED.clear();
        }
        helper.succeed();
    }
}
