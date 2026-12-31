// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockChanges;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFade;
import dev.brms.eris.bridge.BlockFertilize;
import dev.brms.eris.bridge.BlockGrow;
import dev.brms.eris.bridge.GrowthHooks;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LeavesDecay;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.StructureGrow;
import dev.brms.eris.mc1211.platform.BoneMealSupport;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The growth and fade hooks of ADR-064, decided at the action site by the growth Mixins after every
 * mod had its say, so a cancel is final. Each switch ({@link GrowthMixinSupport}) is on only while
 * a plugin listens to the matching event.
 */
final class ErisGrowthHooks
        implements GrowthHooks,
                GrowthMixinSupport.Grow,
                GrowthMixinSupport.Fade,
                GrowthMixinSupport.Decay,
                BoneMealSupport.Trees {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<BlockGrow> growHook;
    private final SimpleHookPoint<BlockFade> fadeHook;
    private final SimpleHookPoint<LeavesDecay> decayHook;
    private final ActivatingHookPoint<BlockGrow> growActive;
    private final ActivatingHookPoint<BlockFade> fadeActive;
    private final ActivatingHookPoint<LeavesDecay> decayActive;
    private final SimpleHookPoint<StructureGrow> structureHook;
    private final SimpleHookPoint<BlockFertilize> fertilizeHook;
    private final ActivatingHookPoint<StructureGrow> structureActive;
    private final ActivatingHookPoint<BlockFertilize> fertilizeActive;
    private final Consumer<ServerTickEvent.Post> tickEndListener =
            event -> BoneMealSupport.discard();
    // Holds back what spawns while bone meal or a growth runs (BoneMealSupport).
    private final Consumer<EntityJoinLevelEvent> spawnListener = this::onSpawn;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // A level's key text: the game builds a new String on every ResourceLocation#toString.
    private final Map<ResourceKey<Level>, String> worldKeys = new ConcurrentHashMap<>();
    // Guarded by this.
    private boolean closed;
    private boolean tickEndOn;

    ErisGrowthHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.growHook = new SimpleHookPoint<>("block.grow", logger);
        this.fadeHook = new SimpleHookPoint<>("block.fade", logger);
        this.decayHook = new SimpleHookPoint<>("block.leavesDecay", logger);
        this.growActive = new ActivatingHookPoint<>(growHook, this::sync);
        this.fadeActive = new ActivatingHookPoint<>(fadeHook, this::sync);
        this.decayActive = new ActivatingHookPoint<>(decayHook, this::sync);
        this.structureHook = new SimpleHookPoint<>("block.structureGrow", logger);
        this.fertilizeHook = new SimpleHookPoint<>("block.fertilize", logger);
        this.structureActive = new ActivatingHookPoint<>(structureHook, this::sync);
        this.fertilizeActive = new ActivatingHookPoint<>(fertilizeHook, this::sync);
    }

    @Override
    public HookPoint<BlockGrow> grow() {
        return growActive;
    }

    @Override
    public HookPoint<BlockFade> fade() {
        return fadeActive;
    }

    @Override
    public HookPoint<LeavesDecay> leavesDecay() {
        return decayActive;
    }

    @Override
    public HookPoint<StructureGrow> structure() {
        return structureActive;
    }

    @Override
    public HookPoint<BlockFertilize> fertilize() {
        return fertilizeActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        GrowthMixinSupport.set(
                growHook.hasSubscribers() ? this : null,
                fadeHook.hasSubscribers() ? this : null,
                decayHook.hasSubscribers() ? this : null);
        boolean trees = structureHook.hasSubscribers() || fertilizeHook.hasSubscribers();
        BoneMealSupport.set(trees ? this : null);
        // Stays until close: a use may be left behind in the tick the last listener leaves.
        if (trees && !tickEndOn) {
            NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, tickEndListener);
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.HIGHEST, EntityJoinLevelEvent.class, spawnListener);
            tickEndOn = true;
        }
    }

    synchronized void close() {
        closed = true;
        GrowthMixinSupport.clear(this);
        BoneMealSupport.clear(this);
        if (tickEndOn) {
            NeoForge.EVENT_BUS.unregister(tickEndListener);
            NeoForge.EVENT_BUS.unregister(spawnListener);
        }
    }

    private void onSpawn(EntityJoinLevelEvent event) {
        if (BoneMealSupport.holding()
                && !event.loadedFromDisk()
                && event.getLevel() instanceof ServerLevel level
                && level.getServer().isSameThread()
                && BoneMealSupport.take(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris growth hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    private String worldKey(Level level) {
        return worldKeys.computeIfAbsent(level.dimension(), key -> key.location().toString());
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    @Override
    public BlockState grown(ServerLevel level, BlockPos pos, BlockState state) {
        try {
            if (!growHook.hasSubscribers() || PromotionGuard.active()) {
                return state;
            }
            BlockGrow payload =
                    new BlockGrow(worldKey(level), coord(pos), () -> McBlocks.format(state));
            // A player's bone meal runs inside NeoForge's block capture: what a plugin writes in
            // its handler is not part of the placement.
            boolean capturing = level.captureBlockSnapshots;
            level.captureBlockSnapshots = false;
            List<Entity> holding = BoneMealSupport.holdIn(null);
            try {
                growHook.fire(payload);
            } finally {
                BoneMealSupport.holdIn(holding);
                level.captureBlockSnapshots = capturing;
            }
            if (payload.cancelled()) {
                return null;
            }
            if (!payload.edited()) {
                return state;
            }
            Optional<BlockState> edited = McBlocks.parse(payload.newState());
            if (edited.isPresent()) {
                return edited.get();
            }
            if (failures.add("grow.state")) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "A plugin set a block state on BlockGrowEvent that does not parse; the"
                                + " game's own state is used: "
                                + payload.newState());
            }
            return state;
        } catch (Throwable t) {
            failed("grow", t);
            return state;
        }
    }

    @Override
    public boolean fadeRefused(ServerLevel level, BlockPos pos, BlockState newState) {
        try {
            if (!fadeHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            BlockFade payload =
                    new BlockFade(worldKey(level), coord(pos), () -> McBlocks.format(newState));
            List<Entity> holding = BoneMealSupport.holdIn(null);
            try {
                fadeHook.fire(payload);
            } finally {
                BoneMealSupport.holdIn(holding);
            }
            return payload.cancelled();
        } catch (Throwable t) {
            failed("fade", t);
            return false;
        }
    }

    @Override
    public boolean decayRefused(ServerLevel level, BlockPos pos) {
        try {
            if (!decayHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            LeavesDecay payload = new LeavesDecay(worldKey(level), coord(pos));
            decayHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("leavesDecay", t);
            return false;
        }
    }

    // --- trees and bone meal (ADR-064 section 3) ----------------------------------------------

    @Override
    public boolean wants(boolean grew, boolean fertilizing) {
        // Inside a chunk promotion nothing is captured either (PromotionGuard).
        return (grew && structureHook.hasSubscribers()
                        || fertilizing && fertilizeHook.hasSubscribers())
                && !PromotionGuard.active();
    }

    /** What the plugins left of a change: nothing when refused. */
    private record Verdict(boolean refused, Set<BlockPos> removed) {}

    private static final Verdict UNTOUCHED = new Verdict(false, Set.of());

    /** Who and what, for the two payloads. */
    private record Origin(
            BlockPos at,
            String feature,
            boolean grew,
            boolean fertilizing,
            boolean fromBonemeal,
            Player player) {}

    /**
     * Asks about {@code changes}, which the world holds. Afterwards it holds them as the handlers
     * left them, or the old blocks when refused; nothing has been told of either.
     */
    private Verdict settle(ServerLevel level, List<GrowthCapture.Change> changes, Origin origin) {
        if (changes.isEmpty() || !wants(origin.grew(), origin.fertilizing())) {
            return UNTOUCHED;
        }
        BlockChanges view = null;
        boolean cancelled = false;
        try {
            GrowthCapture.revert(level, changes);
            view = GrowthCapture.view(changes);
            cancelled = ask(level, view, origin);
        } catch (Throwable t) {
            // The game's own result stands.
            failed("structure", t);
            view = null;
        }
        return cancelled
                ? new Verdict(true, Set.of())
                : new Verdict(false, GrowthCapture.write(level, changes, view));
    }

    private boolean ask(ServerLevel level, BlockChanges blocks, Origin origin) {
        Optional<PlayerBridge> player =
                origin.player() instanceof ServerPlayer real && !(real instanceof FakePlayer)
                        ? Optional.of(bridge.wrap(real))
                        : Optional.empty();
        String worldKey = worldKey(level);
        BlockCoord at = coord(origin.at());
        // What a handler writes is its own, not part of a mod's capture around this.
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        List<Entity> holding = BoneMealSupport.holdIn(null);
        try {
            boolean cancelled = false;
            if (origin.grew() && structureHook.hasSubscribers()) {
                StructureGrow structure =
                        new StructureGrow(
                                worldKey,
                                at,
                                Optional.ofNullable(origin.feature()),
                                origin.fromBonemeal(),
                                player,
                                blocks);
                structureHook.fire(structure);
                cancelled = structure.cancelled();
            }
            if (origin.fertilizing() && fertilizeHook.hasSubscribers()) {
                BlockFertilize fertilize =
                        new BlockFertilize(worldKey, at, player, blocks, cancelled);
                fertilizeHook.fire(fertilize);
                cancelled = fertilize.cancelled();
            }
            return cancelled;
        } finally {
            BoneMealSupport.holdIn(holding);
            level.captureBlockSnapshots = capturing;
        }
    }

    @Override
    public boolean useRefused(
            ServerLevel level,
            BoneMealSupport.Use use,
            Player player,
            List<BlockSnapshot> snapshots) {
        try {
            List<GrowthCapture.Change> changes =
                    GrowthCapture.changes(level, snapshots, null, List.of());
            Verdict verdict =
                    settle(
                            level,
                            changes,
                            new Origin(use.at(), use.feature(), use.grew(), true, true, player));
            // NeoForge reverts and keeps the item; a single removed position is a refusal too.
            if (verdict.refused() || changes.size() == 1 && !verdict.removed().isEmpty()) {
                // The old blocks are back already. NeoForge would replay every captured step on
                // them, and a neighbour that loses its support in between would break.
                snapshots.clear();
                use.held().clear();
                resend(player);
                return true;
            }
            // NeoForge walks this very list after the hook returns.
            snapshots.removeIf(snapshot -> verdict.removed().contains(snapshot.getPos()));
            BoneMealSupport.release(level, use.held(), verdict.removed());
            return false;
        } catch (Throwable t) {
            failed("useBonemeal", t);
            BoneMealSupport.release(level, use.held(), Set.of());
            return false;
        }
    }

    /** The client predicted the use of the item (ADR-022 Amendment J). */
    private static void resend(Player player) {
        if (player instanceof ServerPlayer real
                && !(real instanceof FakePlayer)
                && real.connection != null
                && !real.hasDisconnected()) {
            real.containerMenu.sendAllDataToRemote();
        }
    }

    /** What ran under a capture switched on here or around this. */
    private record Captured(List<BlockSnapshot> snapshots, boolean nested) {}

    private static Captured capture(ServerLevel level, Runnable action) {
        boolean nested = level.captureBlockSnapshots;
        int start = level.capturedBlockSnapshots.size();
        level.captureBlockSnapshots = true;
        boolean done = false;
        try {
            action.run();
            done = true;
        } finally {
            level.captureBlockSnapshots = nested;
            // What was written before a throw is still told to the world.
            if (!done && !nested) {
                List<BlockSnapshot> added = GrowthCapture.since(level, start);
                List<BlockSnapshot> left = new ArrayList<>(added);
                added.clear();
                GrowthCapture.announce(level, left);
            }
        }
        List<BlockSnapshot> added = GrowthCapture.since(level, start);
        List<BlockSnapshot> snapshots = new ArrayList<>(added);
        added.clear();
        return new Captured(snapshots, nested);
    }

    /** Gives the captured changes back to an outer capture, or announces them. */
    private static void release(ServerLevel level, Captured captured, Set<BlockPos> removed) {
        List<BlockSnapshot> left = captured.snapshots();
        left.removeIf(snapshot -> removed.contains(snapshot.getPos()));
        if (captured.nested()) {
            level.capturedBlockSnapshots.addAll(left);
        } else {
            GrowthCapture.announce(level, left);
        }
    }

    @Override
    public boolean bonemeal(
            ServerLevel level,
            BoneMealSupport.Use use,
            Player player,
            boolean dispenser,
            Runnable action) {
        Verdict verdict = UNTOUCHED;
        boolean decided = false;
        try {
            // Outside the catch below: what the game throws stays the game's.
            Captured captured = capture(level, action);
            try {
                verdict =
                        settle(
                                level,
                                GrowthCapture.changes(level, captured.snapshots(), null, List.of()),
                                new Origin(
                                        use.at(),
                                        use.feature(),
                                        use.grew(),
                                        true,
                                        !dispenser,
                                        player));
            } catch (Throwable t) {
                failed("bonemeal", t);
            }
            if (!verdict.refused()) {
                release(level, captured, verdict.removed());
            }
            decided = true;
        } finally {
            if (decided && verdict.refused()) {
                use.held().clear();
            } else {
                BoneMealSupport.release(level, use.held(), verdict.removed());
            }
        }
        return verdict.refused();
    }

    @Override
    public boolean natural(
            ServerLevel level,
            BlockPos pos,
            BlockState sapling,
            List<BlockPos> saplings,
            ConfiguredFeature<?, ?> feature,
            BooleanSupplier place) {
        boolean[] placed = {false};
        List<Entity> held = new ArrayList<>(0);
        Verdict verdict = UNTOUCHED;
        try {
            Captured captured;
            List<Entity> outer = BoneMealSupport.holdIn(held);
            try {
                captured = capture(level, () -> placed[0] = place.getAsBoolean());
            } finally {
                BoneMealSupport.holdIn(outer);
            }
            try {
                if (placed[0]) {
                    var key =
                            level.registryAccess()
                                    .registryOrThrow(Registries.CONFIGURED_FEATURE)
                                    .getKey(feature);
                    verdict =
                            settle(
                                    level,
                                    GrowthCapture.changes(
                                            level, captured.snapshots(), sapling, saplings),
                                    new Origin(
                                            pos,
                                            key == null ? null : key.toString(),
                                            true,
                                            false,
                                            false,
                                            null));
                }
            } catch (Throwable t) {
                failed("natural", t);
            }
            if (verdict.refused()) {
                held.clear();
                return false;
            }
            release(level, captured, verdict.removed());
            return placed[0];
        } finally {
            BoneMealSupport.release(level, held, verdict.removed());
        }
    }
}
