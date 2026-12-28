// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockDropItems;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerInteract;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.BlockDropMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Silverfish;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-031 Amendment B in game: {@code BlockDropItemEvent} (V3, drop contents) and the tri-state
 * interaction result (V5). Fixtures are NeoForge listeners: one at {@code HIGH} that adds known
 * drops before the bridge sees the event, one at {@code LOWEST} that edits the list after the
 * plugin, as a mod does. The plugin is a subscriber of the bridge hook point.
 *
 * <p>Paper facts these tests encode (build 133, verified by javap on {@code
 * ServerPlayerGameMode#destroyBlock}): {@code setDropItems(false)} skips the loot, {@code
 * spawnAfterBreak} and the drop event but keeps the experience; the drop event fires for player
 * breaks only, with an empty list in creative and for a wrong-tool break.
 */
@SuppressWarnings("try")
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BlockDropItemsGameTests {

    private BlockDropItemsGameTests() {}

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

    private static ServerPlayer mockPlayer(GameTestHelper helper, GameType mode) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-d-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(mode);
        return player;
    }

    private static void remove(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /**
     * Inside the structure (16 by 16): only its chunks are certain to be entity-ticking, and
     * elsewhere a query can miss an item or orb that was just spawned.
     */
    private static BlockPos spot(GameTestHelper helper, int dx, int dz) {
        BlockPos pos = helper.absolutePos(new BlockPos(dx, 3, dz));
        require(helper, helper.getLevel().isPositionEntityTicking(pos), "not ticking: " + pos);
        return pos;
    }

    private static <N extends Event> Runnable listen(
            EventPriority priority, Class<N> type, Consumer<N> listener) {
        NeoForge.EVENT_BUS.addListener(priority, true, type, listener);
        return () -> NeoForge.EVENT_BUS.unregister(listener);
    }

    /** Starts from a clean ring and puts the switches back. */
    private static final class Rig implements AutoCloseable {
        private final GameTestHelper helper;

        Rig(GameTestHelper helper) {
            this.helper = helper;
            FinalVerdicts.reset();
        }

        @Override
        public void close() {
            VetoSettings.blocks = true;
            VetoSettings.valueBlocks = true;
            FinalVerdicts.reset();
            // These tests pop experience and spawn items: leave none behind for a neighbour that
            // counts orbs around its own block (a break-experience test in the default batch).
            AABB all = new AABB(helper.absolutePos(new BlockPos(0, 0, 0))).inflate(40);
            helper.getLevel()
                    .getEntitiesOfClass(ExperienceOrb.class, all)
                    .forEach(ExperienceOrb::discard);
            helper.getLevel()
                    .getEntitiesOfClass(ItemEntity.class, all)
                    .forEach(ItemEntity::discard);
        }
    }

    private static ItemEntity drop(GameTestHelper helper, BlockPos pos, ItemStack stack) {
        return new ItemEntity(
                helper.getLevel(), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack);
    }

    /** A HIGH fixture that adds a diamond, an emerald and a gold ingot to every drop list. */
    private static Runnable addKnownDrops(GameTestHelper helper, BlockPos pos) {
        return listen(
                EventPriority.HIGH,
                BlockDropsEvent.class,
                event -> {
                    event.getDrops().add(drop(helper, pos, new ItemStack(Items.DIAMOND, 2)));
                    event.getDrops().add(drop(helper, pos, new ItemStack(Items.EMERALD, 3)));
                    event.getDrops().add(drop(helper, pos, new ItemStack(Items.GOLD_INGOT, 4)));
                });
    }

    private static void clearArea(GameTestHelper helper, BlockPos pos) {
        AABB around = new AABB(pos).inflate(4);
        helper.getLevel().getEntitiesOfClass(ItemEntity.class, around).forEach(ItemEntity::discard);
        helper.getLevel()
                .getEntitiesOfClass(ExperienceOrb.class, around)
                .forEach(ExperienceOrb::discard);
        helper.getLevel().getEntitiesOfClass(Silverfish.class, around).forEach(Silverfish::discard);
    }

    /** The spawned items around {@code pos} as sorted {@code "<count>x<key>"} strings. */
    private static List<String> items(GameTestHelper helper, BlockPos pos) {
        List<String> out = new ArrayList<>();
        for (ItemEntity entity :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(4))) {
            out.add(
                    entity.getItem().getCount()
                            + "x"
                            + BuiltInRegistries.ITEM.getKey(entity.getItem().getItem()));
        }
        Collections.sort(out);
        return out;
    }

    /**
     * The experience of the orbs around {@code pos}, merged orbs counted ({@link ExperienceOrbs}).
     */
    private static int orbValue(GameTestHelper helper, BlockPos pos) {
        int total = 0;
        for (ExperienceOrb orb :
                helper.getLevel()
                        .getEntitiesOfClass(ExperienceOrb.class, new AABB(pos).inflate(4))) {
            total += ExperienceOrbs.total(orb);
        }
        return total;
    }

    /**
     * Proves the cause: awarding 2 experience pops two orbs of 1, and one time in forty the second
     * merges into the first. The sum of {@code getValue()} is then 1, the real total still 2.
     */
    @GameTest(template = "empty", batch = "eris_drops")
    public static void experienceOrbsMergeSoTheTotalIsValueTimesCount(GameTestHelper helper) {
        BlockPos pos = spot(helper, 2, 14);
        net.minecraft.world.phys.Vec3 at = Vec3.atCenterOf(pos);
        int merged = 0;
        int trials = 2000;
        for (int i = 0; i < trials; i++) {
            clearArea(helper, pos);
            ExperienceOrb.award(helper.getLevel(), at, 2);
            int naive = 0;
            for (ExperienceOrb orb :
                    helper.getLevel()
                            .getEntitiesOfClass(ExperienceOrb.class, new AABB(pos).inflate(4))) {
                naive += orb.getValue();
            }
            if (naive != 2) {
                merged++;
            }
            require(
                    helper,
                    orbValue(helper, pos) == 2,
                    "the real total is 2: " + orbValue(helper, pos));
        }
        clearArea(helper, pos);
        require(helper, merged > 0, "no orb merged in " + trials + " awards: nothing was proved");
        System.out.println(
                "ERIS-ORB-MERGE awards whose getValue() sum lost an orb: " + merged + "/" + trials);
        helper.succeed();
    }

    private static int silverfish(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel()
                .getEntitiesOfClass(Silverfish.class, new AABB(pos).inflate(4))
                .size();
    }

    private static int indexOf(BlockDropItems event, String typeKey) {
        for (int i = 0; i < event.size(); i++) {
            if (event.original(i).typeKey().equals(typeKey)) {
                return i;
            }
        }
        return -1;
    }

    // --- Audit --------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = "eris_drops")
    public static void theDestroyBlockHookIsApplied(GameTestHelper helper) {
        require(
                helper,
                MixinAudit.isApplied("ServerPlayerGameModeDestroyMixin"),
                "ServerPlayerGameModeDestroyMixin was applied");
        helper.succeed();
    }

    // --- V3: drop contents --------------------------------------------------------------------

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aPluginEditsTheDropsAndALowestModCannotUndoIt(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 2, 2);
        try (Rig ignored = new Rig(helper)) {
            clearArea(helper, pos);
            helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
            AtomicInteger sizeSeen = new AtomicInteger(-1);
            Runnable known = addKnownDrops(helper, pos);
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems event) -> {
                                sizeSeen.set(event.size());
                                // Remove the emerald, replace the diamond by iron, add a copper.
                                event.remove(indexOf(event, "minecraft:emerald"));
                                event.replace(
                                        indexOf(event, "minecraft:diamond"),
                                        ItemSnapshot.of("minecraft:iron_ingot", 5));
                                event.add(ItemSnapshot.of("minecraft:copper_ingot", 6));
                            });
            // The LOWEST fixture puts the removed emerald back, turns the iron back into diamonds
            // and adds an extra drop of its own, as an auto-smelt or loot mod would.
            ItemEntity[] emerald = new ItemEntity[1];
            Runnable early =
                    listen(
                            EventPriority.NORMAL,
                            BlockDropsEvent.class,
                            event -> {
                                for (ItemEntity e : event.getDrops()) {
                                    if (e.getItem().is(Items.EMERALD)) {
                                        emerald[0] = e;
                                    }
                                }
                            });
            Runnable late =
                    listen(
                            EventPriority.LOWEST,
                            BlockDropsEvent.class,
                            event -> {
                                if (emerald[0] != null) {
                                    event.getDrops().add(emerald[0]);
                                }
                                for (ItemEntity e : event.getDrops()) {
                                    if (e.getItem().is(Items.IRON_INGOT)) {
                                        e.setItem(new ItemStack(Items.DIAMOND, 2));
                                    }
                                }
                                event.getDrops().add(drop(helper, pos, new ItemStack(Items.STICK)));
                            });
            try {
                player.gameMode.destroyBlock(pos);
                List<String> spawned = items(helper, pos);
                require(helper, sizeSeen.get() == 4, "the plugin saw dirt and three drops");
                List<String> expected =
                        new ArrayList<>(
                                List.of(
                                        "1xminecraft:dirt",
                                        "1xminecraft:stick",
                                        "4xminecraft:gold_ingot",
                                        "5xminecraft:iron_ingot",
                                        "6xminecraft:copper_ingot"));
                Collections.sort(expected);
                require(
                        helper,
                        spawned.equals(expected),
                        "removed stays removed, the replacement and the addition stay, the mod's"
                                + " extra survives: "
                                + spawned);
                require(helper, FinalVerdicts.pending == 0, "no stale record");
            } finally {
                plugin.close();
                late.run();
                early.run();
                known.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void withTheBlocksValueSwitchOffTheModRestoresTheItems(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 2, 6);
        try (Rig ignored = new Rig(helper)) {
            VetoSettings.valueBlocks = false;
            clearArea(helper, pos);
            helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
            Runnable known = addKnownDrops(helper, pos);
            ItemEntity[] emerald = new ItemEntity[1];
            Runnable early =
                    listen(
                            EventPriority.NORMAL,
                            BlockDropsEvent.class,
                            event -> {
                                for (ItemEntity e : event.getDrops()) {
                                    if (e.getItem().is(Items.EMERALD)) {
                                        emerald[0] = e;
                                    }
                                }
                            });
            Runnable late =
                    listen(
                            EventPriority.LOWEST,
                            BlockDropsEvent.class,
                            event -> event.getDrops().add(emerald[0]));
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems event) ->
                                    event.remove(indexOf(event, "minecraft:emerald")));
            try {
                player.gameMode.destroyBlock(pos);
                require(
                        helper,
                        items(helper, pos).contains("3xminecraft:emerald"),
                        "the mod put the emerald back: " + items(helper, pos));
                require(helper, FinalVerdicts.pending == 0, "nothing recorded");
            } finally {
                plugin.close();
                late.run();
                early.run();
                known.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void cancellingTheDropEventKeepsTheExperience(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 2, 10);
        try (Rig ignored = new Rig(helper)) {
            clearArea(helper, pos);
            helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
            Runnable known = addKnownDrops(helper, pos);
            Runnable late =
                    listen(
                            EventPriority.LOWEST,
                            BlockDropsEvent.class,
                            event ->
                                    event.getDrops()
                                            .add(drop(helper, pos, new ItemStack(Items.STICK))));
            Subscription breakSub =
                    bridge.blocks().hooks().breakBlock().subscribe((BlockBreak e) -> e.exp(7));
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems event) -> event.cancelled(true));
            try {
                player.gameMode.destroyBlock(pos);
                require(
                        helper,
                        items(helper, pos).isEmpty(),
                        "nothing spawned, not even what the mod added: " + items(helper, pos));
                require(
                        helper,
                        orbValue(helper, pos) == 7,
                        "the experience stands: " + orbValue(helper, pos));
            } finally {
                plugin.close();
                breakSub.close();
                late.run();
                known.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void dropItemsFalseKeepsTheExperienceAndSkipsLootAndSilverfish(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 6, 2);
        AtomicInteger dropEvents = new AtomicInteger();
        try (Rig ignored = new Rig(helper)) {
            Runnable known = addKnownDrops(helper, pos);
            Subscription breakSub =
                    bridge.blocks()
                            .hooks()
                            .breakBlock()
                            .subscribe((BlockBreak e) -> {
                                e.exp(5);
                                e.dropItems(false);
                            });
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems event) -> dropEvents.incrementAndGet());
            try {
                // Both settings of the cancel switch: the experience pop does not depend on it.
                for (boolean veto : new boolean[] {true, false}) {
                    VetoSettings.blocks = veto;
                    clearArea(helper, pos);
                    helper.getLevel().setBlock(pos, Blocks.INFESTED_STONE.defaultBlockState(), 3);
                    player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    player.gameMode.destroyBlock(pos);
                    require(
                            helper,
                            items(helper, pos).isEmpty(),
                            "no loot with veto=" + veto + ": " + items(helper, pos));
                    require(
                            helper,
                            orbValue(helper, pos) == 5,
                            "the experience stays with veto="
                                    + veto
                                    + ": "
                                    + orbValue(helper, pos));
                    require(
                            helper,
                            silverfish(helper, pos) == 0,
                            "spawnAfterBreak is skipped with veto=" + veto);
                    require(helper, dropEvents.get() == 0, "no drop event with veto=" + veto);
                    require(helper, FinalVerdicts.pending == 0, "no stale record");
                }
            } finally {
                plugin.close();
                breakSub.close();
                known.run();
            }
            // Control without the drops-off plugin: the silverfish appears, so the test is sound.
            clearArea(helper, pos);
            helper.getLevel().setBlock(pos, Blocks.INFESTED_STONE.defaultBlockState(), 3);
            Subscription only =
                    bridge.blocks().hooks().breakBlock().subscribe((BlockBreak e) -> e.exp(5));
            try {
                player.gameMode.destroyBlock(pos);
                require(helper, silverfish(helper, pos) == 1, "the control spawns the silverfish");
            } finally {
                only.close();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aCreativeBreakFiresTheEventWithAnEmptyListAfterTheBlockIsGone(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.CREATIVE);
        BlockPos pos = spot(helper, 6, 6);
        List<String> log = new ArrayList<>();
        try (Rig ignored = new Rig(helper)) {
            helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems event) ->
                                    log.add(
                                            event.size()
                                                    + "/"
                                                    + event.state()
                                                    + "/airNow="
                                                    + helper.getLevel()
                                                            .getBlockState(pos)
                                                            .isAir()));
            try {
                player.gameMode.destroyBlock(pos);
                require(
                        helper,
                        log.equals(List.of("0/minecraft:stone/airNow=true")),
                        "one empty event for the broken state, after the break: " + log);
                require(helper, items(helper, pos).isEmpty(), "and nothing dropped");
            } finally {
                plugin.close();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aWrongToolBreakFiresTheEventWithAnEmptyList(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 6, 10);
        List<Integer> sizes = new ArrayList<>();
        try (Rig ignored = new Rig(helper)) {
            clearArea(helper, pos);
            helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems event) -> sizes.add(event.size()));
            try {
                player.gameMode.destroyBlock(pos);
                require(helper, sizes.equals(List.of(0)), "one empty event: " + sizes);
                require(helper, items(helper, pos).isEmpty(), "bare-handed stone drops nothing");
            } finally {
                plugin.close();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void dropsAfterThe64thAreNeverOffered(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 10, 2);
        AtomicInteger offered = new AtomicInteger();
        try (Rig ignored = new Rig(helper)) {
            clearArea(helper, pos);
            helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
            Runnable many =
                    listen(
                            EventPriority.HIGH,
                            BlockDropsEvent.class,
                            event -> {
                                for (int i = 0; i < 65; i++) {
                                    event.getDrops()
                                            .add(drop(helper, pos, new ItemStack(Items.STICK)));
                                }
                            });
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems event) -> {
                                offered.set(event.size());
                                for (int i = 0; i < event.size(); i++) {
                                    event.remove(i);
                                }
                            });
            try {
                player.gameMode.destroyBlock(pos);
                require(helper, offered.get() == 64, "64 offered: " + offered.get());
                require(
                        helper,
                        items(helper, pos).size() == 2,
                        "the two beyond the 64th spawn untouched: " + items(helper, pos));
            } finally {
                plugin.close();
                many.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aModCancelledDropEventReachesOnlyAskingPluginsAndAppliesNothing(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 10, 6);
        List<String> log = new ArrayList<>();
        try (Rig ignored = new Rig(helper)) {
            clearArea(helper, pos);
            helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
            Runnable mod =
                    listen(
                            EventPriority.HIGH,
                            BlockDropsEvent.class,
                            event -> event.setCanceled(true));
            Subscription plain =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems event) -> log.add("plain"));
            try {
                player.gameMode.destroyBlock(pos);
                require(helper, log.isEmpty(), "a plugin that did not ask is not called: " + log);
            } finally {
                plain.close();
            }
            helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
            Subscription asking =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe(
                                    (BlockDropItems event) -> {
                                        log.add("vetoed=" + event.vetoed());
                                        event.cancelled(false);
                                    },
                                    () -> true);
            try {
                player.gameMode.destroyBlock(pos);
                require(helper, log.equals(List.of("vetoed=true")), "asked once: " + log);
                require(helper, items(helper, pos).isEmpty(), "the mod's cancel stands");
            } finally {
                asking.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aDropOnlyPluginNeedsNoBreakPlugin(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 10, 10);
        AtomicInteger fired = new AtomicInteger();
        try (Rig ignored = new Rig(helper)) {
            clearArea(helper, pos);
            helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
            require(
                    helper,
                    !bridge.blocks().hooks().breakBlock().hasSubscribers()
                            && BlockDropMixinSupport.handler() == null,
                    "nothing is installed before the first subscriber");
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems event) -> fired.incrementAndGet());
            try {
                require(
                        helper,
                        BlockDropMixinSupport.handler() != null,
                        "the destroyBlock handler is on");
                player.gameMode.destroyBlock(pos);
                require(helper, fired.get() == 1, "the event fired once: " + fired.get());
                require(helper, items(helper, pos).size() == 1, "the dirt dropped");
            } finally {
                plugin.close();
            }
            require(
                    helper,
                    BlockDropMixinSupport.handler() == null,
                    "closing the last subscriber removes the handler");
            helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
            player.gameMode.destroyBlock(pos);
            require(helper, fired.get() == 1, "no event after the subscription closed");
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aCreativeBreakPopsTheExperienceAPluginSet(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.CREATIVE);
        BlockPos pos = spot(helper, 6, 14);
        List<Integer> seeded = new ArrayList<>();
        AtomicInteger dropEvents = new AtomicInteger();
        boolean[] dropsOff = {false};
        try (Rig ignored = new Rig(helper)) {
            Subscription breakSub =
                    bridge.blocks()
                            .hooks()
                            .breakBlock()
                            .subscribe((BlockBreak e) -> {
                                seeded.add(e.exp());
                                e.exp(4);
                                e.dropItems(!dropsOff[0]);
                            });
            Subscription dropSub =
                    bridge.blocks()
                            .hooks()
                            .dropItems()
                            .subscribe((BlockDropItems e) -> dropEvents.incrementAndGet());
            try {
                // Paper pops getExpToDrop for any removed block: the default is 0 in creative, and
                // a plugin's amount is popped after the (empty) drop event.
                clearArea(helper, pos);
                helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                player.gameMode.destroyBlock(pos);
                require(helper, seeded.equals(List.of(0)), "the default is 0: " + seeded);
                require(helper, dropEvents.get() == 1, "the empty event fired once");
                require(
                        helper,
                        orbValue(helper, pos) == 4,
                        "the experience was popped: " + orbValue(helper, pos));
                // With the drops off: no event, the experience still pops.
                dropsOff[0] = true;
                clearArea(helper, pos);
                helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                player.gameMode.destroyBlock(pos);
                require(helper, dropEvents.get() == 1, "no event with the drops off");
                require(
                        helper,
                        orbValue(helper, pos) == 4,
                        "and the experience pops: " + orbValue(helper, pos));
            } finally {
                dropSub.close();
                breakSub.close();
            }
            // Only a break plugin: the pop does not need a drops subscriber.
            dropsOff[0] = false;
            Subscription alone =
                    bridge.blocks().hooks().breakBlock().subscribe((BlockBreak e) -> e.exp(2));
            try {
                clearArea(helper, pos);
                helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                player.gameMode.destroyBlock(pos);
                require(
                        helper,
                        orbValue(helper, pos) == 2,
                        "a break-only plugin pops too: " + orbValue(helper, pos));
            } finally {
                alone.close();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aWrongToolBreakSeedsZeroAndPopsThePluginsExperience(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 10, 14);
        List<Integer> seeded = new ArrayList<>();
        int[] set = {-1};
        try (Rig ignored = new Rig(helper)) {
            Subscription breakSub =
                    bridge.blocks()
                            .hooks()
                            .breakBlock()
                            .subscribe((BlockBreak e) -> {
                                seeded.add(e.exp());
                                if (set[0] >= 0) {
                                    e.exp(set[0]);
                                }
                            });
            try {
                // Bare hands cannot harvest diamond ore: no drops, no default experience.
                clearArea(helper, pos);
                helper.getLevel().setBlock(pos, Blocks.DIAMOND_ORE.defaultBlockState(), 3);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                set[0] = 4;
                player.gameMode.destroyBlock(pos);
                require(helper, seeded.equals(List.of(0)), "bare hands seed 0: " + seeded);
                require(helper, items(helper, pos).isEmpty(), "and drop nothing");
                require(
                        helper,
                        orbValue(helper, pos) == 4,
                        "the plugin's amount pops: " + orbValue(helper, pos));
                // An iron pickaxe harvests it: the game's own amount (3 to 7 for diamond ore).
                clearArea(helper, pos);
                helper.getLevel().setBlock(pos, Blocks.DIAMOND_ORE.defaultBlockState(), 3);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
                set[0] = -1;
                player.gameMode.destroyBlock(pos);
                require(
                        helper,
                        seeded.size() == 2 && seeded.get(1) >= 3 && seeded.get(1) <= 7,
                        "the pickaxe seeds the game's amount: " + seeded);
                require(
                        helper,
                        orbValue(helper, pos) == seeded.get(1),
                        "and exactly it pops: " + orbValue(helper, pos));
            } finally {
                breakSub.close();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    // --- V5: the tri-state interaction result -------------------------------------------------

    private static PlayerInteractEvent.RightClickBlock click(ServerPlayer player, BlockPos pos) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        return CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit);
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aPluginSeesAModsDenyAndAnAllowChangesNothing(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 14, 2);
        List<String> seen = new ArrayList<>();
        try (Rig ignored = new Rig(helper)) {
            Runnable mod =
                    listen(
                            EventPriority.NORMAL,
                            PlayerInteractEvent.RightClickBlock.class,
                            event -> event.setUseBlock(TriState.FALSE));
            Subscription plugin =
                    bridge.blocks()
                            .gameplay()
                            .interact()
                            .subscribe((PlayerInteract event) -> {
                                seen.add(event.useBlockResult() + "/" + event.useItemResult());
                                event.useBlockResult(Tri.TRUE);
                                event.useItemResult(Tri.TRUE);
                            });
            try {
                var result = click(player, pos);
                require(
                        helper,
                        seen.equals(List.of("FALSE/UNDEFINED")),
                        "seeded from the event: " + seen);
                require(
                        helper,
                        result.getUseBlock() == TriState.FALSE,
                        "a plugin ALLOW does not lift a mod's deny: " + result.getUseBlock());
                require(
                        helper,
                        result.getUseItem() == TriState.DEFAULT,
                        "and writes nothing to the item half: " + result.getUseItem());
                require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aPluginAllowSurvivesALateModReset(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 14, 6);
        try (Rig ignored = new Rig(helper)) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            PlayerInteractEvent.RightClickBlock.class,
                            event -> event.setUseBlock(TriState.DEFAULT));
            Subscription plugin =
                    bridge.blocks()
                            .gameplay()
                            .interact()
                            .subscribe((PlayerInteract event) -> event.useBlockResult(Tri.TRUE));
            try {
                var result = click(player, pos);
                // The game reads "!= FALSE", so a reset to DEFAULT is the same as an allow.
                require(
                        helper,
                        result.getUseBlock() != TriState.FALSE && !result.isCanceled(),
                        "the interaction goes through: " + result.getUseBlock());
                require(helper, FinalVerdicts.pending == 0, "no verdict bit was needed");
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_drops")
    public static void aPluginDenyOverAModTrueStaysDenied(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper, GameType.SURVIVAL);
        BlockPos pos = spot(helper, 14, 10);
        try (Rig ignored = new Rig(helper)) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            PlayerInteractEvent.RightClickBlock.class,
                            event -> event.setUseBlock(TriState.TRUE));
            Subscription plugin =
                    bridge.blocks()
                            .gameplay()
                            .interact()
                            .subscribe((PlayerInteract event) -> event.useBlockResult(Tri.FALSE));
            try {
                var result = click(player, pos);
                require(
                        helper,
                        result.getUseBlock() == TriState.FALSE,
                        "the plugin's deny is final: " + result.getUseBlock());
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }
}
