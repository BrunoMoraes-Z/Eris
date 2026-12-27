// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockDamage;
import dev.brms.eris.bridge.BlockDestroy;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.StructureGrow;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the destroy and mining hooks of ADR-067. Hooks are global, so they run in their
 * own batch.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class MiningGameTests {

    private static final String BATCH = "eris_mining";

    private MiningGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static BlockHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.blocks().hooks();
    }

    private record Bot(ServerPlayer player, EmbeddedChannel channel) {}

    private static Bot join(GameTestHelper helper, BlockPos near) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-m-" + id.toString().substring(0, 8)), false);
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
        player.moveTo(near.getX() - 1.5, near.getY(), near.getZ() + 0.5);
        return new Bot(player, channel);
    }

    private static void leave(GameTestHelper helper, Bot bot) {
        helper.getLevel().getServer().getPlayerList().remove(bot.player());
    }

    /** A clear cell with a stone under it. */
    private static BlockPos scene(GameTestHelper helper, int x) {
        BlockPos pos = helper.absolutePos(new BlockPos(x, 3, 2));
        clear(helper, pos);
        set(helper, pos.below(), Blocks.STONE.defaultBlockState());
        return pos;
    }

    private static void set(GameTestHelper helper, BlockPos pos, BlockState state) {
        helper.getLevel().setBlock(pos, state, 2 | 16);
    }

    private static void clear(GameTestHelper helper, BlockPos pos) {
        ServerLevel level = helper.getLevel();
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 3, 1))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        AABB around = new AABB(pos).inflate(3);
        level.getEntitiesOfClass(ItemEntity.class, around).forEach(ItemEntity::discard);
        level.getEntitiesOfClass(ExperienceOrb.class, around).forEach(ExperienceOrb::discard);
    }

    private static int items(GameTestHelper helper, BlockPos pos) {
        return helper
                .getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))
                .stream()
                .mapToInt(item -> item.getItem().getCount())
                .sum();
    }

    private static int experience(GameTestHelper helper, BlockPos pos) {
        return helper
                .getLevel()
                .getEntitiesOfClass(ExperienceOrb.class, new AABB(pos).inflate(3))
                .stream()
                .mapToInt(ExperienceOrbs::total)
                .sum();
    }

    private static Subscription onDestroy(GameTestHelper helper, Consumer<BlockDestroy> handler) {
        return hooks(helper).destroy().subscribe(handler);
    }

    /** The loot of a silenced take-down is empty and can still be added to (ADR-067). */
    @GameTest(template = "empty", batch = BATCH)
    public static void switchedOffLootIsEmptyForTheSilencedPlayerOnly(GameTestHelper helper) {
        Bot bot = join(helper, scene(helper, 2));
        ServerPlayer player = bot.player();
        BlockPos pos = scene(helper, 4);
        BlockState stone = Blocks.STONE.defaultBlockState();
        ItemStack tool = new ItemStack(Items.IRON_PICKAXE);
        dev.brms.eris.mc1211.platform.ModBreakSupport.silence(player);
        List<ItemStack> silenced =
                Block.getDrops(stone, helper.getLevel(), pos, null, player, tool);
        require(
                helper,
                MixinAudit.isApplied("BlockLootDiscardMixin"),
                "BlockLootDiscardMixin was not applied");
        require(helper, silenced.isEmpty(), "loot while silenced: " + silenced);
        silenced.add(ItemStack.EMPTY);
        require(
                helper,
                !Block.getDrops(stone, helper.getLevel(), pos, null, null, tool).isEmpty(),
                "another's loot is gone");
        dev.brms.eris.mc1211.platform.ModBreakSupport.wrenching(null);
        require(
                helper,
                !Block.getDrops(stone, helper.getLevel(), pos, null, player, tool).isEmpty(),
                "still silenced");
        leave(helper, bot);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void destroyRefusedLeavesTheBlockAndDropsNothing(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        set(helper, pos, Blocks.DIRT.defaultBlockState());
        List<BlockDestroy> seen = new ArrayList<>();
        try (Subscription subscription =
                onDestroy(
                        helper,
                        e -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            require(helper, !level.destroyBlock(pos, true), "refused answers false");
            require(helper, level.getBlockState(pos).is(Blocks.DIRT), "block stays");
            require(helper, items(helper, pos) == 0, "no drops");
            require(helper, seen.size() == 1, "asked once: " + seen.size());
            require(helper, seen.get(0).state().equals("minecraft:dirt"), seen.get(0).state());
            require(
                    helper,
                    seen.get(0).newState().equals("minecraft:air") && seen.get(0).dropItems(),
                    seen.get(0).newState());
            seen.clear();
            set(helper, pos, Blocks.AIR.defaultBlockState());
            require(helper, !level.destroyBlock(pos, true) && seen.isEmpty(), "air asks nobody");
        }
        require(helper, !level.destroyBlock(pos, true), "still air");
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void destroyDropsCanBeSwitchedOff(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        try (Subscription subscription = onDestroy(helper, e -> e.dropItems(false))) {
            set(helper, pos, Blocks.DIRT.defaultBlockState());
            require(helper, level.destroyBlock(pos, true), "destroyed");
            require(helper, items(helper, pos) == 0, "switched off: " + items(helper, pos));
        }
        clear(helper, pos);
        set(helper, pos, Blocks.DIRT.defaultBlockState());
        level.destroyBlock(pos, true);
        require(helper, items(helper, pos) == 1, "nothing is left over after the listener");
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void destroyWithoutDropsCannotBeRefused(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        List<BlockDestroy> seen = new ArrayList<>();
        try (Subscription subscription =
                onDestroy(
                        helper,
                        e -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            set(helper, pos, Blocks.DIRT.defaultBlockState());
            require(helper, level.destroyBlock(pos, false), "answers destroyed");
            require(helper, level.getBlockState(pos).isAir(), "the block is gone");
            require(helper, items(helper, pos) == 0, "no drops: " + items(helper, pos));
            require(helper, seen.size() == 1 && !seen.get(0).dropItems(), "still asked");
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void destroyWithoutDropsGainsNone(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        List<BlockDestroy> seen = new ArrayList<>();
        try (Subscription subscription =
                onDestroy(
                        helper,
                        e -> {
                            seen.add(e);
                            e.dropItems(true);
                            e.exp(9);
                        })) {
            set(helper, pos, Blocks.REDSTONE_ORE.defaultBlockState());
            require(helper, level.destroyBlock(pos, false), "destroyed");
            require(helper, items(helper, pos) == 0, "no drops: " + items(helper, pos));
            require(helper, experience(helper, pos) == 0, "no experience");
            require(helper, seen.size() == 1, "still asked");
        }
        clear(helper, pos);
        helper.succeed();
    }

    /** The data of the break effects a destroy of {@code pos} sent to the player near it. */
    private static List<Integer> effects(GameTestHelper helper, Bot bot, BlockPos pos) {
        bot.channel().runPendingTasks();
        bot.channel().flush();
        List<Integer> data = new ArrayList<>();
        for (Object packet : bot.channel().outboundMessages()) {
            if (packet instanceof ClientboundLevelEventPacket event
                    && event.getType() == 2001
                    && event.getPos().equals(pos)) {
                data.add(event.getData());
            }
        }
        bot.channel().outboundMessages().clear();
        return data;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void destroyEffectCanBeChangedAndSwitchedOff(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        Bot bot = join(helper, pos);
        int dirt = Block.getId(Blocks.DIRT.defaultBlockState());
        int gold = Block.getId(Blocks.GOLD_BLOCK.defaultBlockState());
        String[] effect = {null};
        boolean[] play = {true};
        try (Subscription subscription =
                onDestroy(
                        helper,
                        e -> {
                            if (effect[0] != null) {
                                e.effectState(effect[0]);
                            }
                            e.playEffect(play[0]);
                        })) {
            record Case(BlockState block, String effect, boolean play, List<Integer> expected) {}
            for (Case wanted :
                    List.of(
                            new Case(Blocks.DIRT.defaultBlockState(), null, true, List.of(dirt)),
                            new Case(
                                    Blocks.DIRT.defaultBlockState(),
                                    "minecraft:gold_block",
                                    true,
                                    List.of(gold)),
                            new Case(Blocks.DIRT.defaultBlockState(), null, false, List.of()),
                            // The effect block decides whether there is an effect (fire has none).
                            new Case(
                                    Blocks.DIRT.defaultBlockState(),
                                    "minecraft:fire",
                                    true,
                                    List.of()),
                            new Case(
                                    Blocks.FIRE.defaultBlockState(),
                                    "minecraft:gold_block",
                                    true,
                                    List.of(gold)),
                            new Case(
                                    Blocks.DIRT.defaultBlockState(),
                                    "not a block",
                                    true,
                                    List.of(dirt)))) {
                effect[0] = wanted.effect();
                play[0] = wanted.play();
                set(helper, pos, wanted.block());
                effects(helper, bot, pos);
                level.destroyBlock(pos, false);
                List<Integer> sent = effects(helper, bot, pos);
                require(helper, sent.equals(wanted.expected()), wanted + " sent " + sent);
            }
        } finally {
            leave(helper, bot);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void destroyExperienceIsTheGamesUnlessSet(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        int[] read = {-1};
        Integer[] write = {null};
        try (Subscription subscription =
                onDestroy(
                        helper,
                        e -> {
                            read[0] = e.exp();
                            if (write[0] != null) {
                                e.exp(write[0]);
                            }
                        })) {
            set(helper, pos, Blocks.REDSTONE_ORE.defaultBlockState());
            level.destroyBlock(pos, true);
            require(helper, read[0] >= 1 && read[0] <= 5, "the game's amount: " + read[0]);
            int rolled = experience(helper, pos);
            require(helper, rolled >= 1 && rolled <= 5, "rolled " + rolled);
            for (int wanted : new int[] {40, 0, -3}) {
                clear(helper, pos);
                set(helper, pos.below(), Blocks.STONE.defaultBlockState());
                write[0] = wanted;
                set(helper, pos, Blocks.REDSTONE_ORE.defaultBlockState());
                level.destroyBlock(pos, true);
                int got = experience(helper, pos);
                require(helper, got == Math.max(0, wanted), "set " + wanted + ", got " + got);
            }
            // Only with drops.
            clear(helper, pos);
            write[0] = 40;
            set(helper, pos, Blocks.REDSTONE_ORE.defaultBlockState());
            level.destroyBlock(pos, false);
            require(helper, experience(helper, pos) == 0, "no drops, no experience");
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void destroyOfATorchOnAMinedBlockKeepsBothOutcomes(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        Bot bot = join(helper, pos);
        bot.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
        List<String> asked = new ArrayList<>();
        boolean[] refuse = {false};
        try (Subscription breaking =
                        hooks(helper).breakBlock().subscribe((BlockBreak e) -> e.exp(7));
                Subscription destroying =
                        onDestroy(
                                helper,
                                e -> {
                                    asked.add(e.state());
                                    e.cancelled(refuse[0]);
                                })) {
            for (boolean refused : new boolean[] {false, true}) {
                clear(helper, pos);
                refuse[0] = refused;
                asked.clear();
                set(helper, pos, Blocks.REDSTONE_ORE.defaultBlockState());
                set(helper, pos.above(), Blocks.TORCH.defaultBlockState());
                require(helper, bot.player().gameMode.destroyBlock(pos), "mined");
                require(helper, asked.equals(List.of("minecraft:torch")), "asked " + asked);
                require(
                        helper,
                        level.getBlockState(pos.above()).is(Blocks.TORCH) == refused,
                        "torch " + level.getBlockState(pos.above()));
                require(helper, experience(helper, pos) == 7, "xp " + experience(helper, pos));
            }
        } finally {
            leave(helper, bot);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void destroyInsideADestroyKeepsItsOwnChanges(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        BlockPos other = pos.above(2);
        try (Subscription subscription =
                onDestroy(
                        helper,
                        e -> {
                            if (e.block().pos().y() == pos.getY()) {
                                level.destroyBlock(other, true);
                                e.dropItems(false);
                            }
                        })) {
            set(helper, pos, Blocks.DIRT.defaultBlockState());
            set(helper, other, Blocks.GOLD_BLOCK.defaultBlockState());
            level.destroyBlock(pos, true);
            require(helper, level.getBlockState(pos).isAir(), "outer destroyed");
            require(helper, level.getBlockState(other).isAir(), "inner destroyed");
            require(helper, items(helper, pos) == 1, "only the inner drops: " + items(helper, pos));
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void destroyInsideAGrowthTrialAsksNobody(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        List<String> destroyed = new ArrayList<>();
        List<StructureGrow> grown = new ArrayList<>();
        Consumer<BlockDestroy> record = e -> destroyed.add(e.state());
        try (Subscription destroying = onDestroy(helper, record)) {
            // The control: a planted fungus destroys what is in its way through destroyBlock.
            grow(helper, pos, () -> !destroyed.isEmpty());
            require(helper, !destroyed.isEmpty(), "a planted fungus destroyed nothing");
            destroyed.clear();
            try (Subscription growing = hooks(helper).growth().structure().subscribe(grown::add)) {
                grow(helper, pos, () -> !grown.isEmpty());
                require(helper, !grown.isEmpty(), "never grew");
                require(helper, destroyed.isEmpty(), "asked inside the trial: " + destroyed);
            }
        }
        clear(helper, pos);
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-4, 0, -4), pos.offset(4, 16, 4))) {
            set(helper, at, Blocks.AIR.defaultBlockState());
        }
        helper.succeed();
    }

    private static void grow(
            GameTestHelper helper, BlockPos pos, java.util.function.BooleanSupplier until) {
        ServerLevel level = helper.getLevel();
        for (int i = 0; i < 200 && !until.getAsBoolean(); i++) {
            for (BlockPos at :
                    BlockPos.betweenClosed(pos.offset(-4, 0, -4), pos.offset(4, 16, 4))) {
                set(helper, at, Blocks.AIR.defaultBlockState());
            }
            set(helper, pos.below(), Blocks.CRIMSON_NYLIUM.defaultBlockState());
            set(helper, pos, Blocks.CRIMSON_FUNGUS.defaultBlockState());
            // In the stem's way: the feature takes it away with destroyBlock.
            set(helper, pos.above(2), Blocks.DANDELION.defaultBlockState());
            BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL, 1), level, pos, null);
        }
    }

    private static void start(GameTestHelper helper, Bot bot, BlockPos pos) {
        bot.player()
                .gameMode
                .handleBlockBreakAction(
                        pos,
                        ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                        Direction.UP,
                        helper.getLevel().getMaxBuildHeight(),
                        1);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void damageCanRefuseAndForceTheBreak(GameTestHelper helper) {
        BlockPos pos = scene(helper, 2);
        ServerLevel level = helper.getLevel();
        Bot bot = join(helper, pos);
        List<BlockDamage> seen = new ArrayList<>();
        List<String> held = new ArrayList<>();
        boolean[] cancel = {false};
        Boolean[] instaBreak = {null};
        // What the game said, before the handler changes it.
        List<Boolean> asked = new ArrayList<>();
        try (Subscription subscription =
                hooks(helper)
                        .damage()
                        .subscribe((BlockDamage e) -> {
                            seen.add(e);
                            asked.add(e.instaBreak());
                            held.add(e.item().typeKey() + "x" + e.item().count());
                            e.cancelled(cancel[0]);
                            if (instaBreak[0] != null) {
                                e.instaBreak(instaBreak[0]);
                            }
                        })) {
            // A bare hand on stone: nothing breaks.
            set(helper, pos, Blocks.STONE.defaultBlockState());
            start(helper, bot, pos);
            require(helper, seen.size() == 1, "asked " + seen.size());
            require(helper, held.get(0).equals("minecraft:air" + "x0"), "empty hand: " + held);
            require(helper, !asked.get(0), "stone is no insta-mine");
            require(helper, seen.get(0).state().equals("minecraft:stone"), seen.get(0).state());
            require(helper, at(level, pos).is(Blocks.STONE), "stone stays");

            bot.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK, 3));
            instaBreak[0] = true;
            set(helper, pos, Blocks.OBSIDIAN.defaultBlockState());
            start(helper, bot, pos);
            require(helper, held.get(1).equals("minecraft:stick" + "x3"), "held: " + held);
            require(helper, at(level, pos).isAir(), "forced break: " + at(level, pos));

            instaBreak[0] = false;
            set(helper, pos, Blocks.TORCH.defaultBlockState());
            start(helper, bot, pos);
            require(helper, asked.get(2), "a torch breaks at once");
            require(helper, at(level, pos).isAir(), "false does not stop an insta-mine");

            instaBreak[0] = null;
            cancel[0] = true;
            set(helper, pos, Blocks.TORCH.defaultBlockState());
            start(helper, bot, pos);
            require(helper, at(level, pos).is(Blocks.TORCH), "refused: " + at(level, pos));

            seen.clear();
            bot.player().setGameMode(GameType.CREATIVE);
            start(helper, bot, pos);
            require(helper, seen.isEmpty(), "creative mode asks nobody");
            require(helper, at(level, pos).isAir(), "creative broke it");
        } finally {
            leave(helper, bot);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void miningMixinsApplied(GameTestHelper helper) {
        for (String mixin : new String[] {"LevelDestroyBlockMixin", "BlockDamageMixin"}) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    private static BlockState at(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos);
    }
}
