// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BellAction;
import dev.brms.eris.bridge.BlockCanBuild;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BreakProgress;
import dev.brms.eris.bridge.NotePlay;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TntPrime;
import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.OrderProbe;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.ScriptedRandom;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Method;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.NoteBlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The TNT, bell, note block, placement check and break progress hooks of ADR-071 track B6. Every
 * test subscribes and closes its listeners in the same tick.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class BlockActionGameTests {

    private static final String BATCH = "eris_block_actions";

    private BlockActionGameTests() {}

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

    private static void put(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, 2 | 16);
    }

    private static <E> List<E> in(ServerLevel level, BlockPos centre, Class<E> type) {
        return level
                .getEntitiesOfClass(
                        net.minecraft.world.entity.Entity.class,
                        new AABB(centre).inflate(8),
                        type::isInstance)
                .stream()
                .map(type::cast)
                .toList();
    }

    /** Air around a stone floor, with no entities left over. */
    private static BlockPos room(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = helper.absolutePos(new BlockPos(3, 3, 3));
        for (BlockPos pos :
                BlockPos.betweenClosed(centre.offset(-3, -2, -3), centre.offset(3, 3, 3))) {
            put(
                    level,
                    pos,
                    pos.getY() == centre.getY() - 1
                            ? Blocks.STONE.defaultBlockState()
                            : Blocks.AIR.defaultBlockState());
        }
        clearEntities(level, centre);
        return centre;
    }

    private static void clearEntities(ServerLevel level, BlockPos centre) {
        in(level, centre, ItemEntity.class).forEach(ItemEntity::discard);
        in(level, centre, PrimedTnt.class).forEach(PrimedTnt::discard);
    }

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-b-" + id.toString().substring(0, 8)), false);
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

    private static InteractionResult use(
            ServerPlayer player, ItemStack stack, BlockPos block, Direction face) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        return player.gameMode.useItemOn(
                player,
                player.serverLevel(),
                stack,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(block), face, block, false));
    }

    // --- the Mixins and the switches ---------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void theBlockActionMixinsApplied(GameTestHelper helper)
            throws ClassNotFoundException {
        // Loaded on first use, which may be after this test.
        Class.forName("net.minecraft.core.dispenser.DispenseItemBehavior$8");
        Class.forName(NoteBlock.class.getName());
        Class.forName(net.minecraft.world.item.StandingAndWallBlockItem.class.getName());
        for (String mixin :
                List.of(
                        "TntBlockMixin",
                        "TntDispenseMixin",
                        "ExplosionTntMixin",
                        "BellRingMixin",
                        "BellResonanceMixin",
                        "NoteBlockPlayMixin",
                        "BlockItemCanBuildMixin",
                        "StandingAndWallCanBuildMixin",
                        "BreakProgressMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    private static List<Boolean> switches() {
        return List.of(
                BlockActionMixinSupport.tnt() != null,
                BlockActionMixinSupport.bell() != null,
                BlockActionMixinSupport.note() != null,
                BlockActionMixinSupport.canBuild() != null,
                BlockActionMixinSupport.progress() != null);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachBlockActionSiteIsSwitchedOnOnlyByItsOwnListeners(GameTestHelper helper) {
        BlockHooks hooks = hooks(helper);
        require(helper, switches().equals(List.of(false, false, false, false, false)), "idle");
        try (Subscription a = hooks.tntPrime().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(true, false, false, false, false)), "a");
        }
        try (Subscription b = hooks.bell().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(false, true, false, false, false)), "b");
        }
        try (Subscription c = hooks.note().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(false, false, true, false, false)), "c");
        }
        try (Subscription d = hooks.canBuild().subscribe(e -> {})) {
            require(helper, switches().equals(List.of(false, false, false, true, false)), "d");
        }
        try (Subscription e = hooks.breakProgress().subscribe(x -> {})) {
            require(helper, switches().equals(List.of(false, false, false, false, true)), "e");
        }
        require(helper, switches().equals(List.of(false, false, false, false, false)), "after");
        helper.succeed();
    }

    // --- TNT ---------------------------------------------------------------------------------

    private record Seen(List<TntPrime> events, boolean[] refuse) {
        static Seen create() {
            return new Seen(new ArrayList<>(), new boolean[1]);
        }

        Consumer<TntPrime> listener() {
            return event -> {
                events.add(event);
                event.cancelled(refuse[0]);
            };
        }
    }

    /** What every TNT case leaves: one question, then one entity and no block, or neither. */
    private static void outcome(
            GameTestHelper helper,
            BlockPos at,
            Seen seen,
            String what,
            TntPrime.Cause cause,
            TntPrime.Reason reason) {
        ServerLevel level = helper.getLevel();
        boolean refused = seen.refuse()[0];
        int primed = in(level, at, PrimedTnt.class).size();
        boolean block = level.getBlockState(at).is(Blocks.TNT);
        require(helper, seen.events().size() == 1, what + " asked " + seen.events().size());
        TntPrime event = seen.events().getFirst();
        require(
                helper,
                event.cause().orElse(null) == cause && event.reason().orElse(null) == reason,
                what + " causes " + event.cause() + " " + event.reason());
        require(
                helper,
                primed == (refused ? 0 : 1) && block == refused,
                what + " refused=" + refused + " primed=" + primed + " block=" + block);
        require(
                helper,
                !refused
                        || in(level, at, ItemEntity.class).stream()
                                .noneMatch(item -> item.getItem().is(Items.TNT)),
                what + " dropped an item");
    }

    private static final BlockState TNT = Blocks.TNT.defaultBlockState();

    @GameTest(template = "empty", batch = BATCH)
    public static void redstoneAsksBeforeItPrimes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Seen seen = Seen.create();
        try (Subscription s = hooks(helper).tntPrime().subscribe(seen.listener())) {
            for (boolean refuse : new boolean[] {true, false}) {
                seen.refuse()[0] = refuse;
                // Powered when placed: onPlace.
                BlockPos at = room(helper);
                put(level, at.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                seen.events().clear();
                level.setBlock(at, TNT, 2);
                outcome(
                        helper,
                        at,
                        seen,
                        "placed",
                        TntPrime.Cause.REDSTONE,
                        TntPrime.Reason.REDSTONE);
                // Powered later: neighborChanged.
                at = room(helper);
                put(level, at, TNT);
                seen.events().clear();
                level.setBlock(at.east(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
                outcome(
                        helper,
                        at,
                        seen,
                        "powered",
                        TntPrime.Cause.REDSTONE,
                        TntPrime.Reason.REDSTONE);
                require(
                        helper,
                        seen.events().getFirst().sourceBlock().isPresent(),
                        "no source block");
                clearEntities(level, at);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLighterAsksBeforeTheBlockAndTheItemChange(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Seen seen = Seen.create();
        Mock mock = mock(helper);
        try (Subscription s = hooks(helper).tntPrime().subscribe(seen.listener())) {
            for (boolean refuse : new boolean[] {true, false}) {
                seen.refuse()[0] = refuse;
                for (var item : List.of(Items.FLINT_AND_STEEL, Items.FIRE_CHARGE)) {
                    BlockPos at = room(helper);
                    put(level, at, TNT);
                    seen.events().clear();
                    ItemStack stack = new ItemStack(item, 1);
                    use(mock.player(), stack, at, Direction.UP);
                    outcome(
                            helper,
                            at,
                            seen,
                            item.toString(),
                            TntPrime.Cause.PLAYER,
                            TntPrime.Reason.ITEM);
                    ItemStack held = mock.player().getMainHandItem();
                    boolean untouched = held.is(item) && held.getCount() == 1 && !held.isDamaged();
                    require(helper, untouched == refuse, item + " held=" + held);
                    require(
                            helper,
                            seen.events().getFirst().entity().isPresent(),
                            "no player in the event");
                    clearEntities(level, at);
                }
            }
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void arrowsExplosionsFireDispensersAndBreaksAsk(GameTestHelper helper)
            throws ReflectiveOperationException {
        ServerLevel level = helper.getLevel();
        Seen seen = Seen.create();
        Method burnOut =
                FireBlock.class.getDeclaredMethod(
                        "checkBurnOut",
                        Level.class,
                        BlockPos.class,
                        int.class,
                        RandomSource.class,
                        int.class,
                        Direction.class);
        burnOut.setAccessible(true);
        Mock mock = mock(helper);
        try (Subscription s = hooks(helper).tntPrime().subscribe(seen.listener())) {
            for (boolean refuse : new boolean[] {true, false}) {
                seen.refuse()[0] = refuse;

                BlockPos at = room(helper);
                put(level, at, TNT);
                seen.events().clear();
                Arrow arrow = EntityType.ARROW.create(level);
                arrow.setPos(Vec3.atCenterOf(at.above()));
                arrow.igniteForSeconds(5);
                level.getBlockState(at)
                        .onProjectileHit(
                                level,
                                level.getBlockState(at),
                                new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false),
                                arrow);
                outcome(
                        helper,
                        at,
                        seen,
                        "arrow",
                        TntPrime.Cause.PROJECTILE,
                        TntPrime.Reason.PROJECTILE);

                at = room(helper);
                put(level, at, TNT);
                seen.events().clear();
                level.explode(
                        null,
                        at.getX() + 1.5,
                        at.getY() + 0.5,
                        at.getZ() + 0.5,
                        2.0F,
                        Level.ExplosionInteraction.TNT);
                outcome(
                        helper,
                        at,
                        seen,
                        "explosion",
                        TntPrime.Cause.EXPLOSION,
                        TntPrime.Reason.EXPLOSION);

                at = room(helper);
                put(level, at, TNT);
                seen.events().clear();
                burnOut.invoke(
                        Blocks.FIRE, level, at, 300, new ScriptedRandom(), 0, Direction.EAST);
                // A refused burn keeps the block; an allowed one may leave fire in its place.
                outcome(helper, at, seen, "fire", TntPrime.Cause.FIRE, TntPrime.Reason.FIRE);

                at = room(helper);
                BlockPos dispenser = at.west();
                put(
                        level,
                        dispenser,
                        Blocks.DISPENSER
                                .defaultBlockState()
                                .setValue(DispenserBlock.FACING, Direction.EAST));
                put(level, at, TNT);
                DispenserBlockEntity entity =
                        (DispenserBlockEntity) level.getBlockEntity(dispenser);
                entity.setItem(0, new ItemStack(Items.FLINT_AND_STEEL));
                seen.events().clear();
                level.getBlockState(dispenser).tick(level, dispenser, level.getRandom());
                outcome(helper, at, seen, "dispenser", TntPrime.Cause.DISPENSER, null);
                require(
                        helper,
                        entity.getItem(0).is(Items.FLINT_AND_STEEL)
                                && entity.getItem(0).isDamaged() != refuse,
                        "dispenser tool " + entity.getItem(0));

                // An unstable TNT primes when broken; refused, the break goes on without it.
                at = room(helper);
                BlockState unstable = TNT.setValue(TntBlock.UNSTABLE, true);
                put(level, at, unstable);
                seen.events().clear();
                unstable.getBlock().playerWillDestroy(level, at, unstable, mock.player());
                require(
                        helper,
                        seen.events().size() == 1
                                && seen.events().getFirst().reason().isEmpty()
                                && in(level, at, PrimedTnt.class).size() == (refuse ? 0 : 1),
                        "break asked " + seen.events().size());
                clearEntities(level, at);
            }
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatChangesTheTntOrTheHandMakesNoSecondEntity(
            GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int[] asked = {0};
        Mock mock = mock(helper);
        try {
            // Removed by the handler: nothing is primed, and its change stays.
            BlockPos at = room(helper);
            put(level, at, TNT);
            BlockPos first = at;
            try (Subscription s =
                    hooks(helper)
                            .tntPrime()
                            .subscribe(e ->
                                    put(level, first, Blocks.GOLD_BLOCK.defaultBlockState()))) {
                level.setBlock(at.east(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            }
            require(
                    helper,
                    in(level, at, PrimedTnt.class).isEmpty()
                            && level.getBlockState(at).is(Blocks.GOLD_BLOCK),
                    "a removed TNT was primed");

            // A handler that powers the same TNT again: one question, one entity.
            at = room(helper);
            put(level, at, TNT);
            BlockPos second = at;
            try (Subscription s =
                    hooks(helper)
                            .tntPrime()
                            .subscribe(e -> {
                                asked[0]++;
                                level.setBlock(
                                        second.west(),
                                        Blocks.REDSTONE_BLOCK.defaultBlockState(),
                                        3);
                            })) {
                level.setBlock(at.east(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            }
            require(
                    helper,
                    asked[0] == 1 && in(level, at, PrimedTnt.class).size() == 1,
                    "re-entry asked "
                            + asked[0]
                            + " primed "
                            + in(level, at, PrimedTnt.class).size());

            // A handler that takes the lighter away: nothing primed, nothing consumed.
            at = room(helper);
            put(level, at, TNT);
            ServerPlayer player = mock.player();
            try (Subscription s =
                    hooks(helper)
                            .tntPrime()
                            .subscribe(e ->
                                    player.setItemInHand(
                                            InteractionHand.MAIN_HAND,
                                            new ItemStack(Items.DIAMOND)))) {
                use(player, new ItemStack(Items.FIRE_CHARGE), at, Direction.UP);
            }
            require(
                    helper,
                    in(level, at, PrimedTnt.class).isEmpty()
                            && level.getBlockState(at).is(Blocks.TNT)
                            && player.getMainHandItem().is(Items.DIAMOND),
                    "a lighter taken away still primed");
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    // --- bells -------------------------------------------------------------------------------

    private static BlockPos bell(GameTestHelper helper) {
        BlockPos at = room(helper);
        put(helper.getLevel(), at, Blocks.BELL.defaultBlockState());
        return at;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRingAsksOnceAndARefusalIsSilent(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = bell(helper);
        List<BellAction> seen = new ArrayList<>();
        boolean[] refuse = {true};
        BellBlock block = (BellBlock) Blocks.BELL;
        try (Subscription s =
                hooks(helper)
                        .bell()
                        .subscribe(e -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
                            // Ringing from the event does not ask again.
                            if (!refuse[0]) {
                                block.attemptToRing(level, at, Direction.NORTH);
                            }
                        })) {
            require(helper, !block.attemptToRing(level, at, Direction.NORTH), "a refused ring");
            refuse[0] = false;
            require(helper, block.attemptToRing(level, at, null), "an allowed ring");
        }
        require(
                helper,
                seen.size() == 2
                        && seen.getFirst().kind() == BellAction.Kind.RING
                        && seen.getFirst().side().orElseThrow().name().equals("NORTH"),
                "ring events " + seen.size());
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void resonanceHandsTheListToPluginsAndEachRevealCanBeRefused(
            GameTestHelper helper) throws ReflectiveOperationException {
        ServerLevel level = helper.getLevel();
        BlockPos at = bell(helper);
        Method glow =
                BellBlockEntity.class.getDeclaredMethod(
                        "makeRaidersGlow", Level.class, BlockPos.class, List.class);
        glow.setAccessible(true);
        Pillager kept = EntityType.PILLAGER.create(level);
        Pillager taken = EntityType.PILLAGER.create(level);
        Pillager refused = EntityType.PILLAGER.create(level);
        List<net.minecraft.world.entity.LivingEntity> heard = List.of(kept, taken, refused);
        for (var raider : heard) {
            raider.setPos(Vec3.atBottomCenterOf(at.north()));
            level.addFreshEntity(raider);
        }
        List<BellAction.Kind> seen = new ArrayList<>();
        try (Subscription s =
                hooks(helper)
                        .bell()
                        .subscribe(e -> {
                            seen.add(e.kind());
                            if (e.kind() == BellAction.Kind.RESONATE) {
                                require(helper, e.entities().size() == 3, "heard");
                                e.entities(
                                        e.entities().stream()
                                                .filter(x -> !x.uuid().equals(taken.getUUID()))
                                                .toList());
                            } else {
                                e.cancelled(
                                        e.entity().orElseThrow().uuid().equals(refused.getUUID()));
                            }
                        })) {
            glow.invoke(null, level, at, heard);
        }
        boolean good =
                kept.hasEffect(MobEffects.GLOWING)
                        && !taken.hasEffect(MobEffects.GLOWING)
                        && !refused.hasEffect(MobEffects.GLOWING);
        heard.forEach(net.minecraft.world.entity.LivingEntity::discard);
        require(helper, good, "who glows");
        require(
                helper,
                seen.equals(
                        List.of(
                                BellAction.Kind.RESONATE,
                                BellAction.Kind.REVEAL,
                                BellAction.Kind.REVEAL)),
                "bell events " + seen);
        helper.succeed();
    }

    // --- note blocks -------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aNoteCanBeEditedRefusedAndIsNotAskedAfterAModsNo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = room(helper);
        BlockState state = Blocks.NOTE_BLOCK.defaultBlockState();
        put(level, at, state);
        List<String> seen = new ArrayList<>();
        NoteBlockEvent.Play[] after = new NoteBlockEvent.Play[1];
        boolean[] cancel = {false};
        Consumer<NoteBlockEvent.Play> watch = event -> after[0] = event;
        Consumer<NoteBlockEvent.Play> veto = event -> event.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, NoteBlockEvent.Play.class, watch);
        try (Subscription s =
                hooks(helper)
                        .note()
                        .subscribe((NotePlay e) -> {
                            seen.add(e.instrument() + " " + e.note());
                            e.instrument("bell");
                            e.note(24);
                            e.cancelled(cancel[0]);
                        })) {
            require(helper, state.triggerEvent(level, at, 0, 0), "played");
            require(
                    helper,
                    after[0].getInstrument() == NoteBlockInstrument.BELL
                            && after[0].getVanillaNoteId() == 24,
                    "edit not written");
            cancel[0] = true;
            require(helper, !state.triggerEvent(level, at, 0, 0), "refused note played");
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, NoteBlockEvent.Play.class, veto);
            require(helper, !state.triggerEvent(level, at, 0, 0), "vetoed note played");
        } finally {
            NeoForge.EVENT_BUS.unregister(watch);
            NeoForge.EVENT_BUS.unregister(veto);
        }
        require(helper, seen.equals(List.of("harp 0", "harp 0")), "note events " + seen);
        helper.succeed();
    }

    // --- placement checks --------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void thePlacementVerdictIsAskedOnceAndCanBeTurned(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Mock mock = mock(helper);
        List<BlockCanBuild> seen = new ArrayList<>();
        List<Boolean> built = new ArrayList<>();
        boolean[] answer = {false};
        try (Subscription s =
                hooks(helper)
                        .canBuild()
                        .subscribe(e -> {
                            seen.add(e);
                            built.add(e.buildable());
                            e.buildable(answer[0]);
                        })) {
            for (var item : List.of(Items.STONE, Items.TORCH)) {
                BlockPos at = room(helper);
                BlockPos floor = at.below();
                answer[0] = false;
                seen.clear();
                built.clear();
                ItemStack stack = new ItemStack(item, 2);
                use(mock.player(), stack, floor, Direction.UP);
                require(
                        helper,
                        seen.size() == 1 && built.getFirst() && level.getBlockState(at).isAir(),
                        item + " refused: asked " + seen.size() + " " + built);
                require(helper, mock.player().getMainHandItem().getCount() == 2, item + " used up");
                require(helper, seen.getFirst().player().isPresent(), "no player");
                answer[0] = true;
                seen.clear();
                use(mock.player(), new ItemStack(item, 2), floor, Direction.UP);
                require(
                        helper,
                        seen.size() == 1 && !level.getBlockState(at).isAir(),
                        item + " allowed: asked " + seen.size());
            }
            // Against an entity the game says no and a plugin may say yes.
            BlockPos at = room(helper);
            var pig = EntityType.PIG.create(level);
            pig.setPos(Vec3.atBottomCenterOf(at));
            level.addFreshEntity(pig);
            answer[0] = true;
            seen.clear();
            built.clear();
            use(mock.player(), new ItemStack(Items.STONE, 1), at.below(), Direction.UP);
            boolean placed = level.getBlockState(at).is(Blocks.STONE);
            pig.discard();
            require(helper, built.equals(List.of(false)) && placed, "into an entity " + built);
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginDoesNotUndoARefusalAModAddsToTheCheck(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Mock mock = mock(helper);
        OrderProbe.PLACE_REFUSED = true;
        try (Subscription s = hooks(helper).canBuild().subscribe(e -> e.buildable(true))) {
            for (var item : List.of(Items.STONE, Items.TORCH)) {
                BlockPos at = room(helper);
                use(mock.player(), new ItemStack(item, 2), at.below(), Direction.UP);
                require(
                        helper,
                        level.getBlockState(at).isAir()
                                && mock.player().getMainHandItem().getCount() == 2,
                        item + " was placed against the mod");
            }
        } finally {
            OrderProbe.PLACE_REFUSED = false;
            remove(helper, mock);
        }
        helper.succeed();
    }

    // --- break progress ----------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void breakProgressNamesItsEntityAndStaysSilentWithoutOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = room(helper);
        Mock mock = mock(helper);
        List<BreakProgress> seen = new ArrayList<>();
        try (Subscription s =
                hooks(helper)
                        .breakProgress()
                        .subscribe(e -> {
                            seen.add(e);
                            // Showing progress from the event does not ask again.
                            level.destroyBlockProgress(mock.player().getId(), at, 9);
                        })) {
            level.destroyBlockProgress(mock.player().getId(), at, 5);
            level.destroyBlockProgress(mock.player().getId(), at, -1);
            level.destroyBlockProgress(Integer.MIN_VALUE + 7, at, 5);
        } finally {
            remove(helper, mock);
        }
        require(
                helper,
                seen.size() == 2
                        && seen.getFirst().progress() == 0.5F
                        && seen.get(1).progress() == 0.0F
                        && seen.getFirst().entity().isPresent(),
                "progress events " + seen.size());
        helper.succeed();
    }
}
