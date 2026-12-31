// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.CauldronChange;
import dev.brms.eris.bridge.PlayerBucket;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.cauldron.CauldronInteraction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The cauldron, farmland, fluid level, sponge and sculk hooks of ADR-071 track B4. Every test
 * subscribes and closes its listeners in the same tick.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class LevelChangeGameTests {

    private static final String BATCH = "eris_level_change";

    private LevelChangeGameTests() {}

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

    private static PlayerHooks players(GameTestHelper helper) {
        hooks(helper);
        return PluginService.bridge().hooks();
    }

    private static void put(GameTestHelper helper, BlockPos pos, BlockState state) {
        helper.getLevel().setBlock(pos, state, 2 | 16);
    }

    private static BlockState get(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel().getBlockState(pos);
    }

    /** Air around a stone floor, with no items left over. */
    private static BlockPos room(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = helper.absolutePos(new BlockPos(3, 3, 3));
        for (BlockPos pos :
                BlockPos.betweenClosed(centre.offset(-3, -2, -3), centre.offset(3, 3, 3))) {
            level.setBlock(
                    pos,
                    pos.getY() == centre.getY() - 1
                            ? Blocks.STONE.defaultBlockState()
                            : Blocks.AIR.defaultBlockState(),
                    2 | 16);
        }
        drops(helper, centre).forEach(ItemEntity::discard);
        return centre;
    }

    private static List<ItemEntity> drops(GameTestHelper helper, BlockPos centre) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(centre).inflate(6));
    }

    // --- the Mixins and the switches ---------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void theLevelChangeMixinsApplied(GameTestHelper helper)
            throws ClassNotFoundException {
        // Loaded on first use, which may be after this test.
        net.minecraft.world.level.block.SculkSpreader.createLevelSpreader();
        Class.forName(SculkCatalystBlockEntity.CatalystListener.class.getName());
        for (String mixin :
                List.of(
                        "CauldronInteractionMixin",
                        "AbstractCauldronBlockMixin",
                        "LayeredCauldronBlockMixin",
                        "CauldronBlockMixin",
                        "FarmMoistureMixin",
                        "FlowingFluidLevelMixin",
                        "SpongeBlockMixin",
                        "SculkSpreaderMixin",
                        "SculkCatalystListenerMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    private static List<Boolean> switches() {
        return List.of(
                LevelChangeMixinSupport.cauldron() != null,
                LevelChangeMixinSupport.moisture() != null,
                LevelChangeMixinSupport.fluidLevel() != null,
                LevelChangeMixinSupport.sponge() != null,
                LevelChangeMixinSupport.sculk() != null);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachLevelSiteIsSwitchedOnOnlyByItsOwnListeners(GameTestHelper helper) {
        BlockHooks hooks = hooks(helper);
        require(helper, switches().equals(List.of(false, false, false, false, false)), "idle");
        try (Subscription a = hooks.cauldron().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(true, false, false, false, false)), "a");
        }
        try (Subscription b = hooks.moisture().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(false, true, false, false, false)), "b");
        }
        try (Subscription c = hooks.fluidLevel().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(false, false, true, false, false)), "c");
        }
        try (Subscription d = hooks.sponge().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(false, false, false, true, false)), "d");
        }
        try (Subscription e = hooks.sculkBloom().subscribe(x -> {})) {
            require(helper, switches().equals(List.of(false, false, false, false, true)), "e");
        }
        require(helper, switches().equals(List.of(false, false, false, false, false)), "after");
        helper.succeed();
    }

    // --- a player at a cauldron --------------------------------------------------------------

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-l-" + id.toString().substring(0, 8)), false);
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
        return new Mock(player, channel);
    }

    private static void remove(GameTestHelper helper, Mock mock) {
        helper.getLevel().getServer().getPlayerList().remove(mock.player());
    }

    private static Map<String, Integer> items(ServerPlayer player) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                counts.merge(describe(stack), stack.getCount(), Integer::sum);
            }
        }
        return counts;
    }

    private static String describe(ItemStack stack) {
        return stack.getItem() + " " + stack.getComponentsPatch();
    }

    /** One interaction of the game: what is in the hand, the cauldron before and after. */
    private record Use(
            String name,
            java.util.function.Supplier<ItemStack> held,
            BlockState before,
            BlockState after,
            CauldronChange.Reason reason,
            Item gains) {}

    private static BlockState filled(Block block, int level) {
        return block.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, level);
    }

    private static ItemStack waterBottle() {
        return PotionContents.createItemStack(Items.POTION, Potions.WATER);
    }

    private static ItemStack dyed() {
        ItemStack boots = new ItemStack(Items.LEATHER_BOOTS);
        boots.set(DataComponents.DYED_COLOR, new DyedItemColor(0xff0000, true));
        return boots;
    }

    private static ItemStack banner(GameTestHelper helper) {
        ItemStack banner = new ItemStack(Items.WHITE_BANNER, 2);
        var patterns = helper.getLevel().registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
        banner.set(
                DataComponents.BANNER_PATTERNS,
                new BannerPatternLayers.Builder()
                        .add(patterns.getOrThrow(BannerPatterns.CROSS), DyeColor.RED)
                        .build());
        return banner;
    }

    private static List<Use> uses(GameTestHelper helper) {
        BlockState empty = Blocks.CAULDRON.defaultBlockState();
        BlockState water = filled(Blocks.WATER_CAULDRON, 3);
        BlockState two = filled(Blocks.WATER_CAULDRON, 2);
        BlockState snow = filled(Blocks.POWDER_SNOW_CAULDRON, 3);
        BlockState lava = Blocks.LAVA_CAULDRON.defaultBlockState();
        var fill = CauldronChange.Reason.BUCKET_FILL;
        var pour = CauldronChange.Reason.BUCKET_EMPTY;
        return List.of(
                new Use(
                        "water out",
                        () -> new ItemStack(Items.BUCKET, 3),
                        water,
                        empty,
                        fill,
                        Items.WATER_BUCKET),
                new Use(
                        "lava out",
                        () -> new ItemStack(Items.BUCKET),
                        lava,
                        empty,
                        fill,
                        Items.LAVA_BUCKET),
                new Use(
                        "snow out",
                        () -> new ItemStack(Items.BUCKET),
                        snow,
                        empty,
                        fill,
                        Items.POWDER_SNOW_BUCKET),
                new Use(
                        "water in",
                        () -> new ItemStack(Items.WATER_BUCKET),
                        empty,
                        water,
                        pour,
                        Items.BUCKET),
                new Use(
                        "lava in",
                        () -> new ItemStack(Items.LAVA_BUCKET),
                        empty,
                        lava,
                        pour,
                        Items.BUCKET),
                new Use(
                        "snow in",
                        () -> new ItemStack(Items.POWDER_SNOW_BUCKET),
                        empty,
                        snow,
                        pour,
                        Items.BUCKET),
                new Use(
                        "bottle filled",
                        () -> new ItemStack(Items.GLASS_BOTTLE, 4),
                        water,
                        two,
                        CauldronChange.Reason.BOTTLE_FILL,
                        Items.POTION),
                new Use(
                        "bottle into empty",
                        LevelChangeGameTests::waterBottle,
                        empty,
                        filled(Blocks.WATER_CAULDRON, 1),
                        CauldronChange.Reason.BOTTLE_EMPTY,
                        Items.GLASS_BOTTLE),
                new Use(
                        "bottle into water",
                        LevelChangeGameTests::waterBottle,
                        two,
                        water,
                        CauldronChange.Reason.BOTTLE_EMPTY,
                        Items.GLASS_BOTTLE),
                new Use(
                        "armour washed",
                        LevelChangeGameTests::dyed,
                        water,
                        two,
                        CauldronChange.Reason.ARMOR_WASH,
                        Items.LEATHER_BOOTS),
                new Use(
                        "banner washed",
                        () -> banner(helper),
                        water,
                        two,
                        CauldronChange.Reason.BANNER_WASH,
                        Items.WHITE_BANNER),
                new Use(
                        "shulker washed",
                        () -> new ItemStack(Items.RED_SHULKER_BOX),
                        water,
                        two,
                        CauldronChange.Reason.SHULKER_WASH,
                        Items.SHULKER_BOX));
    }

    private static void interact(GameTestHelper helper, ServerPlayer player, BlockPos pos) {
        player.gameMode.useItemOn(
                player,
                helper.getLevel(),
                player.getMainHandItem(),
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    /** Sets up one use; {@code full} leaves no free slot. Returns what the player holds. */
    private static Map<String, Integer> prepare(
            GameTestHelper helper, Mock mock, BlockPos pos, Use use, boolean full) {
        drops(helper, pos).forEach(ItemEntity::discard);
        put(helper, pos, use.before());
        ServerPlayer player = mock.player();
        player.getInventory().clearContent();
        player.getInventory().selected = 0;
        if (full) {
            for (int i = 0; i < player.getInventory().items.size(); i++) {
                player.getInventory().items.set(i, new ItemStack(Items.DIRT, 64));
            }
        }
        player.moveTo(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 0f, 90f);
        player.setItemInHand(InteractionHand.MAIN_HAND, use.held().get());
        return items(player);
    }

    private static int count(Map<String, Integer> items, Item item) {
        return items.entrySet().stream()
                .filter(e -> e.getKey().startsWith(item + " "))
                .mapToInt(Map.Entry::getValue)
                .sum();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void everyInteractionAsksOnceAndARefusalMovesNothing(GameTestHelper helper) {
        BlockPos pos = room(helper);
        Mock mock = mock(helper);
        List<CauldronChange> seen = new ArrayList<>();
        boolean[] refuse = {false};
        try (Subscription s =
                hooks(helper)
                        .cauldron()
                        .subscribe((CauldronChange e) -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
                        })) {
            for (Use use : uses(helper)) {
                for (boolean full : new boolean[] {false, true}) {
                    refuse[0] = true;
                    Map<String, Integer> before = prepare(helper, mock, pos, use, full);
                    seen.clear();
                    interact(helper, mock.player(), pos);
                    String what = use.name() + " full=" + full;
                    require(
                            helper,
                            seen.size() == 1
                                    && seen.getFirst().reason() == use.reason()
                                    && seen.getFirst().entity().isPresent(),
                            what + " asked " + seen.size());
                    require(helper, get(helper, pos) == use.before(), what + " refused block");
                    require(
                            helper,
                            items(mock.player()).equals(before) && drops(helper, pos).isEmpty(),
                            what + " refused items " + items(mock.player()) + " " + before);
                    refuse[0] = false;
                    seen.clear();
                    interact(helper, mock.player(), pos);
                    require(helper, seen.size() == 1, what + " accepted asked " + seen.size());
                    require(
                            helper,
                            get(helper, pos) == use.after(),
                            what + " accepted block " + get(helper, pos));
                    int total =
                            count(items(mock.player()), use.gains())
                                    + drops(helper, pos).stream()
                                            .filter(d -> d.getItem().is(use.gains()))
                                            .mapToInt(d -> d.getItem().getCount())
                                            .sum();
                    require(helper, total >= 1, what + " gave no " + use.gains());
                }
            }
        } finally {
            remove(helper, mock);
            room(helper);
        }
        helper.succeed();
    }

    /** Without a listener, the counts the game itself leaves: the same as with one that allows. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anAllowingListenerChangesNothing(GameTestHelper helper) {
        BlockPos pos = room(helper);
        Mock mock = mock(helper);
        try {
            for (Use use : uses(helper)) {
                for (boolean full : new boolean[] {false, true}) {
                    prepare(helper, mock, pos, use, full);
                    interact(helper, mock.player(), pos);
                    Map<String, Integer> game = items(mock.player());
                    BlockState block = get(helper, pos);
                    int dropped =
                            drops(helper, pos).stream().mapToInt(d -> d.getItem().getCount()).sum();
                    try (Subscription s = hooks(helper).cauldron().subscribe(e -> {})) {
                        prepare(helper, mock, pos, use, full);
                        interact(helper, mock.player(), pos);
                    }
                    require(
                            helper,
                            game.equals(items(mock.player()))
                                    && block == get(helper, pos)
                                    && dropped
                                            == drops(helper, pos).stream()
                                                    .mapToInt(d -> d.getItem().getCount())
                                                    .sum(),
                            use.name() + " full=" + full + " " + game + " " + items(mock.player()));
                }
            }
        } finally {
            remove(helper, mock);
            room(helper);
        }
        helper.succeed();
    }

    /** A handler that changes what the interaction is about to use: nothing is copied or lost. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatChangesTheHandOrTheCauldronRefuses(GameTestHelper helper) {
        BlockPos pos = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        List<Consumer<CauldronChange>> hostile =
                List.of(
                        e -> player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY),
                        e ->
                                player.setItemInHand(
                                        InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND, 7)),
                        e -> player.getMainHandItem().grow(1),
                        e -> put(helper, pos, Blocks.CHEST.defaultBlockState()),
                        e -> put(helper, pos, Blocks.AIR.defaultBlockState()));
        try {
            for (Use use : uses(helper)) {
                for (int i = 0; i < hostile.size(); i++) {
                    prepare(helper, mock, pos, use, false);
                    List<Map<String, Integer>> left = new ArrayList<>();
                    BlockState[] block = {null};
                    Consumer<CauldronChange> act = hostile.get(i);
                    try (Subscription s =
                            hooks(helper)
                                    .cauldron()
                                    .subscribe((CauldronChange e) -> {
                                        act.accept(e);
                                        left.add(items(player));
                                        block[0] = get(helper, pos);
                                    })) {
                        interact(helper, player, pos);
                    }
                    String what = use.name() + " hostile " + i;
                    require(
                            helper,
                            !left.isEmpty() && items(player).equals(left.getLast()),
                            what + " items " + items(player) + " after handler " + left);
                    require(helper, get(helper, pos) == block[0], what + " block");
                    require(helper, drops(helper, pos).isEmpty(), what + " dropped");
                }
            }
        } finally {
            remove(helper, mock);
            room(helper);
        }
        helper.succeed();
    }

    // --- the bucket events at a cauldron (PlayerBucketFill and Empty) ------------------------

    /** The bucket uses of a cauldron, with every bucket poured onto powder snow too. */
    private static List<Use> bucketUses(GameTestHelper helper) {
        List<Use> all =
                new ArrayList<>(
                        uses(helper).stream()
                                .filter(u ->
                                        u.reason() == CauldronChange.Reason.BUCKET_FILL
                                                || u.reason() == CauldronChange.Reason.BUCKET_EMPTY)
                                .toList());
        BlockState snow = filled(Blocks.POWDER_SNOW_CAULDRON, 3);
        all.add(
                new Use(
                        "water onto snow",
                        () -> new ItemStack(Items.WATER_BUCKET),
                        snow,
                        filled(Blocks.WATER_CAULDRON, 3),
                        CauldronChange.Reason.BUCKET_EMPTY,
                        Items.BUCKET));
        all.add(
                new Use(
                        "lava onto snow",
                        () -> new ItemStack(Items.LAVA_BUCKET),
                        snow,
                        Blocks.LAVA_CAULDRON.defaultBlockState(),
                        CauldronChange.Reason.BUCKET_EMPTY,
                        Items.BUCKET));
        all.add(
                new Use(
                        "snow onto snow",
                        () -> new ItemStack(Items.POWDER_SNOW_BUCKET),
                        filled(Blocks.POWDER_SNOW_CAULDRON, 1),
                        snow,
                        CauldronChange.Reason.BUCKET_EMPTY,
                        Items.BUCKET));
        return all;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theBucketEventsAloneFireAtACauldron(GameTestHelper helper) {
        BlockPos pos = room(helper);
        Mock mock = mock(helper);
        List<PlayerBucket> seen = new ArrayList<>();
        boolean[] refuse = {false};
        try (Subscription s =
                players(helper)
                        .bucket()
                        .subscribe((PlayerBucket e) -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
                        })) {
            require(helper, LevelChangeMixinSupport.cauldron() == null, "a level listener");
            for (GameType mode : List.of(GameType.SURVIVAL, GameType.CREATIVE)) {
                mock.player().setGameMode(mode);
                for (Use use : bucketUses(helper)) {
                    String what = use.name() + " " + mode;
                    refuse[0] = true;
                    Map<String, Integer> before = prepare(helper, mock, pos, use, false);
                    seen.clear();
                    interact(helper, mock.player(), pos);
                    require(helper, seen.size() == 1, what + " asked " + seen.size());
                    PlayerBucket e = seen.getFirst();
                    boolean fill = use.reason() == CauldronChange.Reason.BUCKET_FILL;
                    String held = use.held().get().getItem().toString();
                    require(
                            helper,
                            e.kind() == (fill ? PlayerBucket.Kind.FILL : PlayerBucket.Kind.EMPTY)
                                    && e.position().equals(e.clicked())
                                    && e.position().y() == pos.getY()
                                    && e.face() == BlockSide.UP
                                    && e.bucketKey().equals(held)
                                    && e.resultKey().equals(use.gains().toString()),
                            what + " " + e.kind() + " " + e.bucketKey() + " " + e.resultKey());
                    require(helper, get(helper, pos) == use.before(), what + " refused block");
                    require(
                            helper,
                            items(mock.player()).equals(before) && drops(helper, pos).isEmpty(),
                            what + " refused items " + items(mock.player()));
                    refuse[0] = false;
                    seen.clear();
                    prepare(helper, mock, pos, use, false);
                    interact(helper, mock.player(), pos);
                    require(helper, seen.size() == 1, what + " accepted asked " + seen.size());
                    require(helper, get(helper, pos) == use.after(), what + " " + get(helper, pos));
                }
            }
        } finally {
            remove(helper, mock);
            room(helper);
        }
        helper.succeed();
    }

    /**
     * A powder snow bucket places a block when it is used, so a refusal of the bucket event alone
     * must end the click: nothing beside the cauldron, the bucket kept, the client told again.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedPowderSnowBucketEventEndsTheClick(GameTestHelper helper) {
        BlockPos pos = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        try (Subscription s =
                players(helper).bucket().subscribe((PlayerBucket e) -> e.cancelled(true))) {
            for (GameType mode : List.of(GameType.SURVIVAL, GameType.CREATIVE)) {
                player.setGameMode(mode);
                for (InteractionHand hand : InteractionHand.values()) {
                    for (boolean fill : new boolean[] {false, true}) {
                        String what = mode + " " + hand + (fill ? " fill" : " pour");
                        BlockState before =
                                fill
                                        ? filled(Blocks.POWDER_SNOW_CAULDRON, 3)
                                        : filled(Blocks.POWDER_SNOW_CAULDRON, 1);
                        put(helper, pos, before);
                        player.getInventory().clearContent();
                        player.setItemInHand(
                                hand,
                                new ItemStack(fill ? Items.BUCKET : Items.POWDER_SNOW_BUCKET));
                        Map<String, Integer> kept = items(player);
                        mock.channel().outboundMessages().clear();
                        player.gameMode.useItemOn(
                                player,
                                helper.getLevel(),
                                player.getItemInHand(hand),
                                hand,
                                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
                        require(helper, get(helper, pos) == before, what + " cauldron");
                        for (Direction side : Direction.values()) {
                            require(
                                    helper,
                                    !get(helper, pos.relative(side)).is(Blocks.POWDER_SNOW),
                                    what + " placed " + side);
                        }
                        require(helper, items(player).equals(kept), what + " " + items(player));
                        require(helper, drops(helper, pos).isEmpty(), what + " dropped");
                        var sent = mock.channel().outboundMessages();
                        require(
                                helper,
                                sent.stream()
                                                .anyMatch(m ->
                                                        m instanceof ClientboundBlockUpdatePacket)
                                        && sent.stream()
                                                .anyMatch(m ->
                                                        m
                                                                instanceof
                                                                ClientboundContainerSetContentPacket),
                                what + " not resent " + sent);
                    }
                }
            }
        } finally {
            remove(helper, mock);
            room(helper);
        }
        helper.succeed();
    }

    /** Bucket first, then the level, as Paper; and no event for a helper called with no click. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theBucketEventComesBeforeTheLevelEvent(GameTestHelper helper) {
        BlockPos pos = room(helper);
        Mock mock = mock(helper);
        List<String> seen = new ArrayList<>();
        boolean[] refuseBucket = {false};
        boolean[] refuseLevel = {false};
        try (Subscription a =
                        players(helper)
                                .bucket()
                                .subscribe((PlayerBucket e) -> {
                                    seen.add("bucket");
                                    e.cancelled(refuseBucket[0]);
                                });
                Subscription b =
                        hooks(helper)
                                .cauldron()
                                .subscribe((CauldronChange e) -> {
                                    seen.add("level");
                                    e.cancelled(refuseLevel[0]);
                                })) {
            for (Use use : bucketUses(helper)) {
                List<String> both = List.of("bucket", "level");
                Map<String, Integer> before = prepare(helper, mock, pos, use, false);
                refuseBucket[0] = true;
                seen.clear();
                interact(helper, mock.player(), pos);
                require(helper, seen.equals(List.of("bucket")), use.name() + " " + seen);
                require(helper, get(helper, pos) == use.before(), use.name() + " block");
                refuseBucket[0] = false;
                refuseLevel[0] = true;
                before = prepare(helper, mock, pos, use, false);
                seen.clear();
                interact(helper, mock.player(), pos);
                require(helper, seen.equals(both), use.name() + " " + seen);
                require(
                        helper,
                        get(helper, pos) == use.before()
                                && items(mock.player()).equals(before)
                                && drops(helper, pos).isEmpty(),
                        use.name() + " level refused " + items(mock.player()));
                refuseLevel[0] = false;
            }
            put(helper, pos, Blocks.CAULDRON.defaultBlockState());
            mock.player()
                    .setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
            seen.clear();
            CauldronInteraction.emptyBucket(
                    helper.getLevel(),
                    pos,
                    mock.player(),
                    InteractionHand.MAIN_HAND,
                    mock.player().getMainHandItem(),
                    filled(Blocks.WATER_CAULDRON, 3),
                    SoundEvents.BUCKET_EMPTY);
            require(helper, seen.equals(List.of("level")), "no click " + seen);
        } finally {
            remove(helper, mock);
            room(helper);
        }
        helper.succeed();
    }

    /** A bucket handler that changes what is about to be used: nothing is copied or lost. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aBucketHandlerThatChangesTheHandOrTheCauldronRefuses(GameTestHelper helper) {
        BlockPos pos = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        List<Runnable> hostile =
                List.of(
                        () -> player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY),
                        () ->
                                player.setItemInHand(
                                        InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND, 7)),
                        () -> player.getMainHandItem().grow(1),
                        () -> put(helper, pos, Blocks.CHEST.defaultBlockState()),
                        () -> put(helper, pos, Blocks.AIR.defaultBlockState()));
        try {
            for (Use use : bucketUses(helper)) {
                for (int i = 0; i < hostile.size(); i++) {
                    prepare(helper, mock, pos, use, false);
                    List<Map<String, Integer>> left = new ArrayList<>();
                    BlockState[] block = {null};
                    Runnable act = hostile.get(i);
                    try (Subscription s =
                            players(helper)
                                    .bucket()
                                    .subscribe((PlayerBucket e) -> {
                                        act.run();
                                        left.add(items(player));
                                        block[0] = get(helper, pos);
                                    })) {
                        interact(helper, player, pos);
                    }
                    String what = use.name() + " hostile " + i;
                    require(
                            helper,
                            left.size() == 1 && items(player).equals(left.getFirst()),
                            what + " items " + items(player) + " after handler " + left);
                    require(helper, get(helper, pos) == block[0], what + " block");
                    require(helper, drops(helper, pos).isEmpty(), what + " dropped");
                }
            }
        } finally {
            remove(helper, mock);
            room(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedStateIsWritten(GameTestHelper helper) {
        BlockPos pos = room(helper);
        Mock mock = mock(helper);
        String edit = "minecraft:powder_snow_cauldron[level=2]";
        try (Subscription s =
                hooks(helper).cauldron().subscribe((CauldronChange e) -> e.newState(edit))) {
            for (Use use : uses(helper)) {
                prepare(helper, mock, pos, use, false);
                interact(helper, mock.player(), pos);
                require(
                        helper,
                        get(helper, pos) == filled(Blocks.POWDER_SNOW_CAULDRON, 2),
                        use.name() + " " + get(helper, pos));
            }
        } finally {
            remove(helper, mock);
            room(helper);
        }
        helper.succeed();
    }

    // --- the world at a cauldron -------------------------------------------------------------

    private static void drip(Block block, ServerLevel level, BlockPos pos, Fluid fluid) {
        try {
            Method method =
                    net.minecraft.world.level.block.AbstractCauldronBlock.class.getDeclaredMethod(
                            "receiveStalactiteDrip",
                            BlockState.class,
                            net.minecraft.world.level.Level.class,
                            BlockPos.class,
                            Fluid.class);
            method.setAccessible(true);
            method.invoke(block, level.getBlockState(pos), level, pos, fluid);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Rain fills with a small chance, so the block is asked until it takes. */
    private static void rain(GameTestHelper helper, BlockPos pos) {
        ServerLevel level = helper.getLevel();
        BlockState start = get(helper, pos);
        for (int i = 0; i < 500 && get(helper, pos) == start; i++) {
            start.getBlock().handlePrecipitation(start, level, pos, Biome.Precipitation.RAIN);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rainAndDripsAskAndARefusalLeavesTheCauldron(GameTestHelper helper) {
        BlockPos pos = room(helper);
        ServerLevel level = helper.getLevel();
        List<CauldronChange> seen = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription s =
                hooks(helper)
                        .cauldron()
                        .subscribe((CauldronChange e) -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
                        })) {
            for (BlockState before :
                    List.of(
                            Blocks.CAULDRON.defaultBlockState(),
                            filled(Blocks.WATER_CAULDRON, 1))) {
                for (boolean cancel : new boolean[] {true, false}) {
                    refuse[0] = cancel;
                    put(helper, pos, before);
                    seen.clear();
                    rain(helper, pos);
                    require(
                            helper,
                            !seen.isEmpty()
                                    && seen.getFirst().reason()
                                            == CauldronChange.Reason.NATURAL_FILL
                                    && (get(helper, pos) == before) == cancel,
                            "rain on " + before + " cancel=" + cancel);
                    put(helper, pos, before);
                    seen.clear();
                    drip(before.getBlock(), level, pos, Fluids.WATER);
                    require(
                            helper,
                            seen.size() == 1 && (get(helper, pos) == before) == cancel,
                            "drip on " + before + " cancel=" + cancel);
                }
            }
        } finally {
            room(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBurningEntityAsksAndARefusalKeepsTheFireAndTheWater(GameTestHelper helper) {
        BlockPos pos = room(helper);
        ServerLevel level = helper.getLevel();
        var pig = EntityType.PIG.create(level);
        pig.moveTo(pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, 0f, 0f);
        boolean[] refuse = {true};
        List<CauldronChange> seen = new ArrayList<>();
        try (Subscription s =
                hooks(helper)
                        .cauldron()
                        .subscribe((CauldronChange e) -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
                        })) {
            for (BlockState before :
                    List.of(
                            filled(Blocks.WATER_CAULDRON, 3),
                            filled(Blocks.POWDER_SNOW_CAULDRON, 2))) {
                for (boolean cancel : new boolean[] {true, false}) {
                    refuse[0] = cancel;
                    put(helper, pos, before);
                    pig.setRemainingFireTicks(100);
                    seen.clear();
                    before.entityInside(level, pos, pig);
                    BlockState expected =
                            cancel
                                    ? before
                                    : filled(
                                            Blocks.WATER_CAULDRON,
                                            before.getValue(LayeredCauldronBlock.LEVEL) - 1);
                    require(
                            helper,
                            seen.size() == 1
                                    && seen.getFirst().reason() == CauldronChange.Reason.EXTINGUISH
                                    && get(helper, pos) == expected
                                    && pig.isOnFire() == cancel,
                            before + " cancel=" + cancel + " " + get(helper, pos));
                }
            }
        } finally {
            pig.discard();
            room(helper);
        }
        helper.succeed();
    }

    // --- farmland ----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void moistureAsksBothWaysAndCanBeRefusedOrEdited(GameTestHelper helper) {
        BlockPos pos = room(helper);
        ServerLevel level = helper.getLevel();
        BlockState dry = Blocks.FARMLAND.defaultBlockState();
        BlockState half = dry.setValue(FarmBlock.MOISTURE, 4);
        BlockState wet = dry.setValue(FarmBlock.MOISTURE, 7);
        List<String> seen = new ArrayList<>();
        String[] act = {"allow"};
        try (Subscription s =
                hooks(helper)
                        .moisture()
                        .subscribe(e -> {
                            seen.add(e.newState());
                            if (act[0].equals("cancel")) {
                                e.cancelled(true);
                            } else if (act[0].equals("edit")) {
                                e.newState("minecraft:farmland[moisture=2]");
                            } else if (act[0].equals("replace")) {
                                put(helper, pos, Blocks.CHEST.defaultBlockState());
                            }
                        })) {
            for (boolean water : new boolean[] {false, true}) {
                put(
                        helper,
                        pos.east(),
                        water
                                ? Blocks.WATER.defaultBlockState()
                                : Blocks.STONE.defaultBlockState());
                BlockState game = water ? wet : dry.setValue(FarmBlock.MOISTURE, 3);
                for (String what : List.of("allow", "cancel", "edit", "replace")) {
                    act[0] = what;
                    seen.clear();
                    put(helper, pos, half);
                    get(helper, pos).randomTick(level, pos, level.getRandom());
                    BlockState now = get(helper, pos);
                    boolean right =
                            switch (what) {
                                case "allow" -> now == game;
                                case "cancel" -> now == half;
                                case "edit" -> now == dry.setValue(FarmBlock.MOISTURE, 2);
                                default -> now.is(Blocks.CHEST);
                            };
                    require(
                            helper,
                            seen.size() == 1 && right,
                            what + " water=" + water + " " + now);
                }
            }
        } finally {
            room(helper);
        }
        helper.succeed();
    }

    // --- fluid level -------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedFluidLevelNeitherChangesNorSpreads(GameTestHelper helper) {
        BlockPos pos = room(helper);
        ServerLevel level = helper.getLevel();
        // Flowing water with no source: the game dries it up. A neighbour at level 1 with a
        // source behind it: the game raises the level, then spreads.
        BlockState orphan =
                Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 2);
        String[] act = {"allow"};
        List<String> seen = new ArrayList<>();
        try (Subscription s =
                hooks(helper)
                        .fluidLevel()
                        .subscribe(e -> {
                            seen.add(e.newState());
                            if (act[0].equals("cancel")) {
                                e.cancelled(true);
                            } else if (act[0].equals("edit")) {
                                e.newState("minecraft:cobweb");
                            }
                        })) {
            for (String what : List.of("allow", "cancel", "edit")) {
                act[0] = what;
                room(helper);
                seen.clear();
                put(helper, pos, orphan);
                level.getFluidState(pos).tick(level, pos);
                BlockState now = get(helper, pos);
                boolean right =
                        switch (what) {
                            case "cancel" ->
                                    now == orphan
                                            && get(helper, pos.north()).isAir()
                                            && get(helper, pos.east()).isAir();
                            case "edit" -> now.is(Blocks.COBWEB);
                            default -> now != orphan;
                        };
                require(helper, seen.size() == 1 && right, what + " " + now + " " + seen);
                // A fed one that would become stronger.
                room(helper);
                seen.clear();
                put(helper, pos.west(), Blocks.WATER.defaultBlockState());
                BlockState weak =
                        Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 5);
                put(helper, pos, weak);
                level.getFluidState(pos).tick(level, pos);
                now = get(helper, pos);
                boolean spread = !get(helper, pos.east()).isAir();
                right =
                        switch (what) {
                            case "cancel" -> now == weak && !spread;
                            case "edit" -> now.is(Blocks.COBWEB);
                            default -> now != weak && spread;
                        };
                require(helper, seen.size() == 1 && right, what + " fed " + now + " " + spread);
            }
        } finally {
            room(helper);
        }
        helper.succeed();
    }

    // --- sponge ------------------------------------------------------------------------------

    private static final BlockState KELP = Blocks.KELP.defaultBlockState();

    /** Water, a waterlogged slab and a kelp around where the sponge goes. */
    private static void pool(GameTestHelper helper, BlockPos pos) {
        room(helper);
        put(helper, pos.east(), Blocks.WATER.defaultBlockState());
        put(
                helper,
                pos.west(),
                Blocks.OAK_SLAB
                        .defaultBlockState()
                        .setValue(BlockStateProperties.WATERLOGGED, true));
        put(helper, pos.north(), KELP);
        drops(helper, pos).forEach(ItemEntity::discard);
    }

    private static boolean waterlogged(GameTestHelper helper, BlockPos pos) {
        return get(helper, pos).hasProperty(BlockStateProperties.WATERLOGGED)
                && get(helper, pos).getValue(BlockStateProperties.WATERLOGGED);
    }

    private static long kelpDropped(GameTestHelper helper, BlockPos pos) {
        return drops(helper, pos).stream()
                .filter(d -> d.getItem().is(Items.KELP))
                .mapToLong(d -> d.getItem().getCount())
                .sum();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSpongeAsksOnceWithEveryBlockBeforeTouchingAny(GameTestHelper helper) {
        BlockPos pos = room(helper);
        BlockState sponge = Blocks.SPONGE.defaultBlockState();
        String[] act = {"allow"};
        List<Integer> seen = new ArrayList<>();
        boolean[] untouched = {false};
        try {
            // The game's own result, to compare an allowing listener with.
            pool(helper, pos);
            put(helper, pos, sponge);
            require(helper, get(helper, pos).is(Blocks.WET_SPONGE), "no listener: not wet");
            long game = kelpDropped(helper, pos);
            try (Subscription s =
                    hooks(helper)
                            .sponge()
                            .subscribe(e -> {
                                var changes = e.changes();
                                seen.add(changes.size());
                                untouched[0] =
                                        get(helper, pos.east()).is(Blocks.WATER)
                                                && waterlogged(helper, pos.west())
                                                && get(helper, pos.north()).is(Blocks.KELP);
                                for (int i = 0; i < changes.size(); i++) {
                                    var at = changes.position(i);
                                    boolean east = at.x() == pos.getX() + 1 && at.z() == pos.getZ();
                                    if (act[0].equals("remove")
                                            || act[0].equals("keepEast") && east) {
                                        changes.remove(i);
                                    } else if (act[0].equals("airSlab")
                                            && at.x() == pos.getX() - 1) {
                                        changes.replace(i, "minecraft:air");
                                    } else if (act[0].equals("replaceEast") && east) {
                                        changes.replace(i, "minecraft:glass");
                                    }
                                }
                                if (act[0].equals("cancel")) {
                                    e.cancelled(true);
                                }
                            })) {
                for (String what :
                        List.of(
                                "allow",
                                "cancel",
                                "keepEast",
                                "replaceEast",
                                "airSlab",
                                "remove")) {
                    act[0] = what;
                    pool(helper, pos);
                    seen.clear();
                    put(helper, pos, sponge);
                    require(
                            helper,
                            seen.equals(List.of(3)) && untouched[0],
                            what + " asked " + seen + " untouched=" + untouched[0]);
                    boolean wet = get(helper, pos).is(Blocks.WET_SPONGE);
                    boolean east = get(helper, pos.east()).is(Blocks.WATER);
                    boolean slab = waterlogged(helper, pos.west());
                    boolean kelp = get(helper, pos.north()).is(Blocks.KELP);
                    long dropped = kelpDropped(helper, pos);
                    boolean right =
                            switch (what) {
                                case "allow" -> wet && !east && !slab && !kelp && dropped == game;
                                case "cancel" -> !wet && east && slab && kelp && dropped == 0;
                                case "keepEast" -> wet && east && !slab && !kelp;
                                case "replaceEast" ->
                                        wet && get(helper, pos.east()).is(Blocks.GLASS) && !slab;
                                case "airSlab" ->
                                        wet
                                                && get(helper, pos.west()).isAir()
                                                && drops(helper, pos).stream()
                                                        .noneMatch(d ->
                                                                d.getItem().is(Items.OAK_SLAB));
                                default -> wet && east && slab && kelp && dropped == 0;
                            };
                    require(
                            helper,
                            right,
                            what
                                    + " wet="
                                    + wet
                                    + " east="
                                    + east
                                    + " slab="
                                    + slab
                                    + " kelp="
                                    + kelp
                                    + " dropped="
                                    + dropped
                                    + "/"
                                    + game);
                }
            }
        } finally {
            room(helper);
        }
        helper.succeed();
    }

    // --- sculk -------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aCatalystAsksBeforeItsChargeAppears(GameTestHelper helper) {
        BlockPos pos = room(helper);
        ServerLevel level = helper.getLevel();
        put(helper, pos, Blocks.SCULK_CATALYST.defaultBlockState());
        var catalyst = (SculkCatalystBlockEntity) level.getBlockEntity(pos);
        var spreader = catalyst.getListener().getSculkSpreader();
        String[] act = {"allow"};
        List<Integer> seen = new ArrayList<>();
        try (Subscription s =
                hooks(helper)
                        .sculkBloom()
                        .subscribe(e -> {
                            seen.add(e.charge());
                            if (act[0].equals("cancel")) {
                                e.cancelled(true);
                            } else if (act[0].equals("edit")) {
                                e.charge(5000);
                            }
                        })) {
            for (String what : List.of("allow", "cancel", "edit")) {
                act[0] = what;
                seen.clear();
                spreader.clear();
                var zombie = EntityType.ZOMBIE.create(level);
                zombie.moveTo(pos.getX() + 2.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
                catalyst.getListener()
                        .handleGameEvent(
                                level,
                                GameEvent.ENTITY_DIE,
                                GameEvent.Context.of(zombie),
                                zombie.position());
                var cursors = spreader.getCursors();
                boolean right =
                        seen.size() == 1
                                && switch (what) {
                                    case "allow" ->
                                            cursors.size() == 1
                                                    && cursors.getFirst().getCharge()
                                                            == seen.getFirst();
                                    case "cancel" -> cursors.isEmpty();
                                    default ->
                                            cursors.size() == 1
                                                    && cursors.getFirst().getCharge() == 1000;
                                };
                require(helper, right, what + " " + seen + " cursors " + cursors.size());
            }
        } finally {
            spreader.clear();
            room(helper);
        }
        helper.succeed();
    }
}
