// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockDispense;
import dev.brms.eris.bridge.BlockDropItems;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import dev.brms.eris.mc1211.platform.PlacementFrames;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Block break and place hooks (ADR-022). Both come from NeoForge events at {@code LOW} priority
 * (after mods), installed only while a plugin listens ({@link ActivatingHookPoint}); each listener
 * returns at once when its hook has no subscriber, when a mod already cancelled, off the server
 * thread, or when the actor is not a real player (fake players and entities are skipped until
 * ADR-016's policy API, the safe default).
 *
 * <p>Cancel is NeoForge's: {@code BreakEvent} cancel resends the block ({@code
 * CommonHooks.fireBlockBreak}); {@code EntityPlaceEvent} cancel makes {@code
 * CommonHooks.onPlaceItemIntoWorld} restore every captured block snapshot (block and block entity)
 * and the stack size (verified in 21.1.268). One use that captured several snapshots posts {@code
 * EntityMultiPlaceEvent}; all of them go into the one payload (ADR-022 Amendment I). A changed
 * experience amount or a switched-off item drop of a break is handed to {@code BlockDropsEvent},
 * which fires inside the same break.
 *
 * <p>Drops (ADR-031 Amendment B): {@code BlockDropItemEvent} is fired from the same {@code
 * BlockDropsEvent}, with the drops still unspawned. {@code setDropItems(false)} keeps the event
 * cancelled (loot and {@code spawnAfterBreak} are skipped, as on Paper) and the final-veto wrap
 * pops the experience, which the cancel would otherwise lose. A creative break and a wrong-tool
 * break fire no {@code BlockDropsEvent}; the {@code destroyBlock} return hook reports them to
 * {@link #afterBreak} and the empty event fires there, after the block is gone, as on Paper.
 */
final class ErisBlockHooks
        implements BlockHooks,
                dev.brms.eris.mc1211.platform.DispenserMixinSupport.Handler,
                dev.brms.eris.mc1211.platform.BlockDropMixinSupport.Handler,
                ModBreakSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<BlockBreak> breakHook;
    private final SimpleHookPoint<BlockPlace> placeHook;
    private final SimpleHookPoint<BlockDropItems> dropHook;
    private final ActivatingHookPoint<BlockBreak> breakActive;
    private final ActivatingHookPoint<BlockPlace> placeActive;
    private final ActivatingHookPoint<BlockDropItems> dropActive;
    private final Consumer<BlockEvent.BreakEvent> breakListener = this::onBreak;
    private final Consumer<BlockEvent.EntityPlaceEvent> placeListener = this::onPlace;
    private final Consumer<BlockEvent.BreakEvent> takeDownListener = this::onTakeDown;
    private final Consumer<EntityJoinLevelEvent> placeDropListener = this::onPlaceDrop;
    private final Consumer<LivingDropsEvent> placeLootListener = this::onPlaceLoot;
    private final Consumer<BlockDropsEvent> dropsListener = this::onDrops;
    private final ErisFireHooks fire;
    private final ErisFluidHooks fluids;
    private final ErisGrowthHooks growth;
    private final ErisMiningHooks mining;
    private final ErisLevelChangeHooks levels;
    private final ErisSignHooks signs;
    private final ErisBlockActionHooks actions;
    private final ErisDispenseHooks dispensers;
    private final ErisCookingHooks cooking;
    private final ErisMachineBlockHooks machines;
    private final java.util.Set<String> failures = ConcurrentHashMap.newKeySet();
    private final Consumer<ServerTickEvent.Post> tickEndListener =
            event -> PlacementFrames.discard();
    // Guarded by this.
    private boolean tickEndOn;
    private boolean breakOn;
    private boolean placeOn;
    private boolean closed;
    // Main thread only: the outcome of the break being processed, for BlockDropsEvent.
    private PendingDrops pending;

    /**
     * The outcome of a plugin break, valid for the position and the tick of that break only. {@code
     * exp} is -1 when no plugin saw the break event, so the game's amount stands.
     */
    private record PendingDrops(
            ServerPlayer player,
            BlockState state,
            String worldKey,
            long pos,
            long tick,
            int exp,
            boolean dropItems,
            boolean expEdited) {}

    /**
     * Runs a break that a plugin asks for in the middle of another one (ADR-072): what is pending
     * for the outer break is kept, so its experience and {@code setDropItems(false)} still apply,
     * and so is the take-down of a mod's tool.
     */
    boolean nestedBreak(java.util.function.BooleanSupplier destroy) {
        PendingDrops outer = pending;
        ModBreakSupport.Saved takeDown = ModBreakSupport.suspend();
        try {
            return destroy.getAsBoolean();
        } finally {
            ModBreakSupport.resume(takeDown);
            pending = outer;
        }
    }

    ErisBlockHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.breakHook = new SimpleHookPoint<>("block.break", logger);
        this.placeHook = new SimpleHookPoint<>("block.place", logger);
        this.dropHook = new SimpleHookPoint<>("block.dropItems", logger);
        this.breakActive = new ActivatingHookPoint<>(breakHook, this::sync);
        this.placeActive = new ActivatingHookPoint<>(placeHook, this::sync);
        this.dropActive = new ActivatingHookPoint<>(dropHook, this::sync);
        this.fire = new ErisFireHooks(bridge, logger);
        this.fluids = new ErisFluidHooks(bridge, logger, fire);
        fire.whenIgniteChanges(fluids::sync);
        this.growth = new ErisGrowthHooks(bridge, logger);
        this.mining = new ErisMiningHooks(bridge, logger);
        this.levels = new ErisLevelChangeHooks(bridge, logger);
        this.signs = new ErisSignHooks(bridge, logger);
        this.actions = new ErisBlockActionHooks(bridge, logger);
        this.dispensers = new ErisDispenseHooks(bridge, logger);
        this.cooking = new ErisCookingHooks(bridge, logger);
        this.machines = new ErisMachineBlockHooks(dispensers, cooking);
    }

    /**
     * Installs the dispenser handler (ADR-027): the Mixins record projectile sources while a
     * bridge, so a plugin runtime, is open, and post the event only while a plugin listens. Called
     * last in the bridge constructor, so a bridge that fails to build leaves nothing installed.
     */
    void install() {
        dev.brms.eris.mc1211.platform.DispenserMixinSupport.handler(this);
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        // The drops hook needs the break listener too: it correlates the break with its drops.
        boolean wantBreak = breakHook.hasSubscribers() || dropHook.hasSubscribers();
        if (wantBreak && !breakOn) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOW, true, BlockEvent.BreakEvent.class, breakListener);
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOW, true, BlockDropsEvent.class, dropsListener);
            dev.brms.eris.mc1211.platform.BlockDropMixinSupport.handler(this);
        } else if (!wantBreak && breakOn) {
            NeoForge.EVENT_BUS.unregister(breakListener);
            NeoForge.EVENT_BUS.unregister(dropsListener);
            dev.brms.eris.mc1211.platform.BlockDropMixinSupport.clear(this);
        }
        breakOn = wantBreak;
        // The mod tools that take blocks down without a BreakEvent (ADR-067) ask here, only for a
        // plugin that listens to breaks as such.
        if (breakHook.hasSubscribers()) {
            ModBreakSupport.handler(this);
        } else {
            ModBreakSupport.clear(this);
        }
        boolean wantPlace = placeHook.hasSubscribers();
        PlacementFrames.listen(this, wantPlace);
        ModBreakSupport.noting(wantPlace);
        // Stays until close: a frame may be left behind in the tick the last listener leaves.
        if (wantPlace && !tickEndOn) {
            NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, tickEndListener);
            tickEndOn = true;
        }
        if (wantPlace && !placeOn) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOW, true, BlockEvent.EntityPlaceEvent.class, placeListener);
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOWEST, BlockEvent.BreakEvent.class, takeDownListener);
            // Before the item spawn hook, which then sees what is refused here as refused.
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.HIGHEST, EntityJoinLevelEvent.class, placeDropListener);
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOWEST, LivingDropsEvent.class, placeLootListener);
        } else if (!wantPlace && placeOn) {
            NeoForge.EVENT_BUS.unregister(placeListener);
            NeoForge.EVENT_BUS.unregister(takeDownListener);
            NeoForge.EVENT_BUS.unregister(placeDropListener);
            NeoForge.EVENT_BUS.unregister(placeLootListener);
        }
        placeOn = wantPlace;
    }

    synchronized void close() {
        closed = true;
        fire.close();
        fluids.close();
        growth.close();
        mining.close();
        levels.close();
        signs.close();
        actions.close();
        dispensers.close();
        cooking.close();
        PlacementFrames.close(this);
        if (tickEndOn) {
            NeoForge.EVENT_BUS.unregister(tickEndListener);
        }
        dev.brms.eris.mc1211.platform.DispenserMixinSupport.clear(this);
        dev.brms.eris.mc1211.platform.BlockDropMixinSupport.clear(this);
        ModBreakSupport.clear(this);
        ModBreakSupport.noting(false);
        if (breakOn) {
            NeoForge.EVENT_BUS.unregister(breakListener);
            NeoForge.EVENT_BUS.unregister(dropsListener);
        }
        if (placeOn) {
            NeoForge.EVENT_BUS.unregister(placeListener);
            NeoForge.EVENT_BUS.unregister(takeDownListener);
            NeoForge.EVENT_BUS.unregister(placeDropListener);
            NeoForge.EVENT_BUS.unregister(placeLootListener);
        }
        breakOn = placeOn = false;
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris block hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    @Override
    public HookPoint<BlockBreak> breakBlock() {
        return breakActive;
    }

    @Override
    public HookPoint<BlockPlace> placeBlock() {
        return placeActive;
    }

    @Override
    public HookPoint<BlockDropItems> dropItems() {
        return dropActive;
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockIgnite> ignite() {
        return fire.ignite();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockBurn> burn() {
        return fire.burn();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockSpread> spread() {
        return fire.spread();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockForm> form() {
        return fluids.form();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockFlow> flow() {
        return fluids.flow();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockDestroy> destroy() {
        return mining.destroy();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockDamage> damage() {
        return mining.damage();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockDamageAbort> damageAbort() {
        return mining.damageAbort();
    }

    @Override
    public dev.brms.eris.bridge.GrowthHooks growth() {
        return growth;
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.TntPrime> tntPrime() {
        return actions.tntPrime();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BellAction> bell() {
        return actions.bell();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.NotePlay> note() {
        return actions.note();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockCanBuild> canBuild() {
        return actions.canBuild();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BreakProgress> breakProgress() {
        return actions.breakProgress();
    }

    HookPoint<dev.brms.eris.bridge.PlayerBucket> bucket() {
        return fluids.bucket();
    }

    // ADR-027 section 6: fired from the dispenser Mixin, which asks Handler#fire first.
    private final SimpleHookPoint<BlockDispense> dispenseHook =
            new SimpleHookPoint<>("block.dispense", System.getLogger("eris.block.dispense"));

    @Override
    public HookPoint<BlockDispense> dispense() {
        return dispenseHook;
    }

    @Override
    public dev.brms.eris.mc1211.platform.DispenserMixinSupport.Verdict fire(
            BlockSource source, ItemStack stack) {
        if (!dispenseHook.hasSubscribers() || PromotionGuard.active()) {
            return null;
        }
        try {
            // A mod may run a dispense from its chunk load listener (ADR-071).
            if (!source.level().getServer().isSameThread() || PromotionGuard.active()) {
                return null;
            }
            Direction facing = source.state().getValue(DispenserBlock.FACING);
            BlockPos at = source.pos();
            Vec3d facingVector = new Vec3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
            ItemSnapshot before = bridge.itemCodec().snapshot(stack.copyWithCount(1));
            BlockDispense payload =
                    new BlockDispense(
                            worldKey(source.level()),
                            new BlockCoord(at.getX(), at.getY(), at.getZ()),
                            before,
                            facingVector);
            dispenseHook.fire(payload);
            if (payload.cancelled()) {
                return new dev.brms.eris.mc1211.platform.DispenserMixinSupport.Verdict(
                        true, null, null);
            }
            ItemStack edited = null;
            if (!before.equals(payload.item())) {
                ItemStack converted = bridge.itemCodec().toStack(payload.item());
                edited = converted.isEmpty() ? null : converted;
            }
            Vec3d velocity = payload.velocity();
            Vec3 editedVelocity =
                    velocity == null || velocity.equals(facingVector)
                            ? null
                            : new Vec3(velocity.x(), velocity.y(), velocity.z());
            return new dev.brms.eris.mc1211.platform.DispenserMixinSupport.Verdict(
                    false, edited, editedVelocity);
        } catch (Throwable t) {
            failed("dispense", t);
            return null;
        }
    }

    @Override
    public void projectileSource(BlockSource source, Entity projectile) {
        try {
            if (!(projectile instanceof Projectile) || !source.level().getServer().isSameThread()) {
                return;
            }
            BlockPos at = source.pos();
            dev.brms.eris.mc1211.platform.DispenserSources.put(
                    projectile,
                    new BlockRef(
                            worldKey(source.level()),
                            new BlockCoord(at.getX(), at.getY(), at.getZ())));
        } catch (Throwable t) {
            failed("dispenseSource", t);
        }
    }

    @Override
    public dev.brms.eris.bridge.HookPoint<dev.brms.eris.bridge.SignOpen> signOpen() {
        return signs.open();
    }

    @Override
    public dev.brms.eris.bridge.MachineBlockHooks machines() {
        return machines;
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockExperience> experience() {
        return bridge.playerHooks().experience().blockExperience();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockBreakBlock> breakByBlock() {
        return dispensers.breakByBlock();
    }

    private static boolean realPlayer(Object actor) {
        return actor instanceof ServerPlayer && !(actor instanceof FakePlayer);
    }

    private static String worldKey(Level level) {
        return level.dimension().location().toString();
    }

    /**
     * A mod is about to take a block down and hand out its drops itself (ADR-067): plugins get the
     * {@code BlockBreakEvent} now, while a refusal still moves no item. A changed experience amount
     * has no effect: the mod hands out what it always did. Plugins only: no NeoForge event, so no
     * pending drops outcome and no final-veto record. A handler that changed the block counts as a
     * refusal, or the mod would take the new one.
     */
    @Override
    public ModBreakSupport.Verdict ask(ServerLevel level, BlockPos pos, ServerPlayer player) {
        boolean entered = false;
        try {
            if (!breakHook.hasSubscribers()
                    || !level.getServer().isSameThread()
                    || !(entered =
                            BridgeReentry.enter(
                                    BridgeReentry.Kind.BLOCK_BREAK, level, pos.asLong()))) {
                return ModBreakSupport.Verdict.GO;
            }
            BlockState state = level.getBlockState(pos);
            BlockBreak payload =
                    new BlockBreak(
                            bridge.wrap(player),
                            worldKey(level),
                            pos.getX(),
                            pos.getY(),
                            pos.getZ(),
                            McBlocks.format(state),
                            0,
                            false);
            breakHook.fire(payload);
            if (payload.cancelled() || level.getBlockState(pos) != state) {
                resend(level, pos, player);
                return ModBreakSupport.Verdict.REFUSED;
            }
            return payload.dropItems()
                    ? ModBreakSupport.Verdict.GO
                    : ModBreakSupport.Verdict.NO_DROPS;
        } catch (Throwable t) {
            failed("modBreak", t);
            return ModBreakSupport.Verdict.GO;
        } finally {
            if (entered) {
                BridgeReentry.exit();
            }
        }
    }

    /** The client may have predicted the take-down: it gets the block and its inventory again. */
    private static void resend(ServerLevel level, BlockPos pos, ServerPlayer player) {
        player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity != null) {
            var update = blockEntity.getUpdatePacket();
            if (update != null) {
                player.connection.send(update);
            }
        }
        player.containerMenu.sendAllDataToRemote();
    }

    /**
     * Whether this "placement" is an allowed take-down (ADR-067 Amendment A): a plugin that refused
     * it would have the blocks put back with their drops already handed out, so none is asked.
     * Every position of the change either keeps its block (a neighbour that only changed state) or
     * was only emptied, and one of them is the block the player was allowed to take.
     */
    private static boolean takeDown(
            ServerLevel level, ServerPlayer player, BlockEvent.EntityPlaceEvent event) {
        boolean noted = false;
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            java.util.Set<BlockPos> seen = new java.util.HashSet<>();
            for (BlockSnapshot snapshot : multi.getReplacedBlockSnapshots()) {
                BlockPos at = snapshot.getPos();
                // The first snapshot of a position holds what was there before the click.
                if (!seen.add(at)) {
                    continue;
                }
                BlockState old = snapshot.getState();
                BlockState now = level.getBlockState(at);
                if (now.getBlock() != old.getBlock()) {
                    if (!ModBreakSupport.leftBehind(old, now)) {
                        return false;
                    }
                    noted |= ModBreakSupport.noted(level, player, at);
                }
            }
        } else {
            BlockPos at = event.getPos();
            noted =
                    ModBreakSupport.noted(level, player, at)
                            && ModBreakSupport.leftBehind(
                                    event.getBlockSnapshot().getState(), level.getBlockState(at));
        }
        if (noted) {
            ModBreakSupport.used();
        }
        return noted;
    }

    // A mod that posts BreakEvent itself and was not refused.
    private void onTakeDown(BlockEvent.BreakEvent event) {
        if (realPlayer(event.getPlayer())
                && event.getLevel() instanceof ServerLevel level
                && level.getServer().isSameThread()) {
            ModBreakSupport.allowed(level, (ServerPlayer) event.getPlayer(), event.getPos());
        }
    }

    private void onBreak(BlockEvent.BreakEvent event) {
        boolean entered = false;
        try {
            // ADR-028: a mod-cancelled break reaches plugins only while one asked for it. A break
            // nobody listens to as such is still tracked while a plugin listens to its drops.
            boolean mod = event.isCanceled();
            boolean breakWanted = mod ? breakHook.wantsCancelled() : breakHook.hasSubscribers();
            boolean dropsWanted = !mod && dropHook.hasSubscribers();
            if (!breakWanted && !dropsWanted) {
                return;
            }
            if (!realPlayer(event.getPlayer())
                    || !(event.getLevel() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return;
            }
            ServerPlayer player = (ServerPlayer) event.getPlayer();
            var pos = event.getPos();
            if (ModBreakSupport.wasAnswered(player, pos)) {
                // Asked before the mod handed something out: once per click.
                return;
            }
            if (!breakWanted) {
                // Only the drops are wanted: no BlockBreak payload, only the correlation marker.
                pending =
                        new PendingDrops(
                                player,
                                event.getState(),
                                worldKey(level),
                                pos.asLong(),
                                level.getServer().getTickCount(),
                                -1,
                                true,
                                false);
                return;
            }
            if (!(entered =
                    BridgeReentry.enter(BridgeReentry.Kind.BLOCK_BREAK, level, pos.asLong()))) {
                return;
            }
            // The game's own amount for this tool (an ore drops none under silk touch), and none in
            // creative mode or when the tool cannot harvest the block, where Paper seeds 0 too.
            int exp =
                    player.isCreative() || !event.getState().canHarvestBlock(level, pos, player)
                            ? 0
                            : event.getState()
                                    .getExpDrop(
                                            level,
                                            pos,
                                            level.getBlockEntity(pos),
                                            player,
                                            player.getMainHandItem());
            BlockBreak payload =
                    new BlockBreak(
                            bridge.wrap(player),
                            worldKey(level),
                            pos.getX(),
                            pos.getY(),
                            pos.getZ(),
                            McBlocks.format(event.getState()),
                            exp,
                            mod);
            breakHook.fire(payload);
            if (mod) {
                // Sticky veto: nothing the plugins wrote is applied.
                pending = null;
            } else if (payload.cancelled()) {
                event.setCanceled(true);
                pending = null;
                if (VetoSettings.blocks) {
                    FinalVerdicts.record(event, FinalVerdicts.CANCEL);
                }
            } else if (ModBreakSupport.isWrenching(player)) {
                // The mod hands the drops out itself and destroys without them: no drops outcome.
                pending = null;
                if (level.getBlockState(pos) != event.getState()) {
                    // As for a mod's own site: the mod would take the new block.
                    event.setCanceled(true);
                    resend(level, pos, player);
                } else if (!payload.dropItems()) {
                    ModBreakSupport.silence(player);
                }
            } else {
                // Always set: the plugin saw this amount, so exactly it drops (NeoForge would roll
                // an ore's amount again).
                pending =
                        new PendingDrops(
                                player,
                                event.getState(),
                                worldKey(level),
                                pos.asLong(),
                                level.getServer().getTickCount(),
                                payload.exp(),
                                payload.dropItems(),
                                payload.exp() != exp);
            }
        } catch (Throwable t) {
            failed("onBreak", t);
        } finally {
            if (entered) {
                BridgeReentry.exit();
            }
        }
    }

    private void onDrops(BlockDropsEvent event) {
        PendingDrops outcome = pending;
        if (outcome == null) {
            return;
        }
        try {
            // A mod may cancel the break after this hook (and a creative break fires no drops
            // event): the outcome then stays set, so it applies only to the same position in the
            // same tick and never to a later machine or explosion break.
            if (outcome.tick() != event.getLevel().getServer().getTickCount()) {
                pending = null;
                return;
            }
            if (outcome.pos() != event.getPos().asLong()
                    || !outcome.worldKey().equals(worldKey(event.getLevel()))) {
                return;
            }
            pending = null;
            if (event.isCanceled()) {
                // A mod cancelled the drops: its veto stands, the plugin outcome has nothing to
                // apply to (ADR-028 row 2). A drops listener that asked for such events still
                // sees it, cancelled.
                if (outcome.dropItems() && dropHook.wantsCancelled()) {
                    fireDrops(event, outcome, true);
                }
                return;
            }
            if (!outcome.dropItems()) {
                // Paper's setDropItems(false) skips the loot, spawnAfterBreak and the drop event
                // but still pops the experience; NeoForge's cancel skips all of them, so the
                // experience is popped by the final-veto wrap (POP_XP).
                event.setCanceled(true);
                int bits = FinalVerdicts.POP_XP;
                if (VetoSettings.blocks) {
                    bits |= FinalVerdicts.CANCEL | FinalVerdicts.CLEAR_DROPS;
                }
                FinalVerdicts.record(event, bits);
                if (outcome.exp() >= 0) {
                    event.setDroppedExperience(outcome.exp());
                }
                return;
            }
            if (outcome.exp() >= 0) {
                event.setDroppedExperience(outcome.exp());
                // ADR-031 A.1 (V7): only an experience amount the plugin changed is final.
                if (outcome.expEdited() && VetoSettings.valueBlocks) {
                    FinalVerdicts.recordInt(event, FinalVerdicts.SET_XP, outcome.exp());
                }
            }
            if (dropHook.hasSubscribers()) {
                fireDrops(event, outcome, false);
            }
        } catch (Throwable t) {
            failed("onDrops", t);
        }
    }

    /**
     * Fires {@code BlockDropItemEvent} for the drops of {@code event} and applies the plugins'
     * edits to the live list: removal by reference, {@code setItem} on a replaced entity, new
     * entities appended, and a cancel that empties the list but leaves the event itself (and so the
     * experience and {@code spawnAfterBreak}) alone. Nothing is built when nobody listens.
     */
    private void fireDrops(BlockDropsEvent event, PendingDrops outcome, boolean vetoed) {
        List<ItemEntity> drops = event.getDrops();
        int shown = Math.min(drops.size(), BlockDropItems.MAX_ITEMS);
        ItemEntity[] refs = new ItemEntity[shown];
        List<dev.brms.eris.bridge.ItemSnapshot> snapshots = new ArrayList<>(shown);
        for (int i = 0; i < shown; i++) {
            refs[i] = drops.get(i);
            snapshots.add(bridge.itemCodec().snapshot(refs[i].getItem()));
        }
        BlockPos pos = event.getPos();
        BlockDropItems payload =
                new BlockDropItems(
                        bridge.wrap(outcome.player()),
                        outcome.worldKey(),
                        pos.getX(),
                        pos.getY(),
                        pos.getZ(),
                        McBlocks.format(outcome.state()),
                        snapshots,
                        vetoed);
        dropHook.fire(payload);
        if (vetoed || !payload.edited()) {
            return;
        }
        if (payload.cancelled()) {
            drops.clear();
            if (VetoSettings.blocks) {
                FinalVerdicts.record(event, FinalVerdicts.CLEAR_DROPS);
            }
            return;
        }
        long removedMask = payload.removedMask();
        List<ItemEntity> removed = new ArrayList<>(2);
        List<ItemEntity> replacedRefs = new ArrayList<>(2);
        List<ItemStack> replacedStacks = new ArrayList<>(2);
        for (int i = 0; i < shown; i++) {
            if ((removedMask & (1L << i)) != 0) {
                removed.add(refs[i]);
                continue;
            }
            var replacement = payload.replacement(i);
            if (replacement == null) {
                continue;
            }
            ItemStack stack = convert(replacement);
            if (stack == null) {
                continue;
            }
            if (stack.isEmpty()) {
                removed.add(refs[i]);
            } else {
                refs[i].setItem(stack);
                replacedRefs.add(refs[i]);
                replacedStacks.add(stack);
            }
        }
        for (ItemEntity gone : removed) {
            for (int i = drops.size() - 1; i >= 0; i--) {
                if (drops.get(i) == gone) {
                    drops.remove(i);
                }
            }
        }
        List<ItemEntity> added = new ArrayList<>(payload.addedItems().size());
        for (var snapshot : payload.addedItems()) {
            ItemStack stack = convert(snapshot);
            if (stack != null && !stack.isEmpty()) {
                ItemEntity entity = newDrop(event.getLevel(), pos, stack);
                drops.add(entity);
                added.add(entity);
            }
        }
        if (VetoSettings.valueBlocks) {
            // The one allocation of the amendment: on the edit path only (ADR-031 A.3).
            FinalVerdicts.recordDrops(
                    event,
                    new FinalVerdicts.DropEdits(
                            removed.toArray(new ItemEntity[0]),
                            replacedRefs.toArray(new ItemEntity[0]),
                            replacedStacks.toArray(new ItemStack[0]),
                            added.toArray(new ItemEntity[0])));
        }
    }

    private ItemStack convert(dev.brms.eris.bridge.ItemSnapshot snapshot) {
        try {
            return bridge.itemCodec().toStack(snapshot);
        } catch (RuntimeException e) {
            failed("dropItemsStack", e);
            return null;
        }
    }

    /**
     * A drop at the block's centre, built like {@code Block#popResource} but without randomness.
     */
    private static ItemEntity newDrop(ServerLevel level, BlockPos pos, ItemStack stack) {
        double half = EntityType.ITEM.getHeight() / 2.0;
        ItemEntity entity =
                new ItemEntity(
                        level, pos.getX() + 0.5, pos.getY() + 0.5 - half, pos.getZ() + 0.5, stack);
        entity.setDefaultPickUpDelay();
        return entity;
    }

    /**
     * The {@code destroyBlock} return hook: a break that produced no {@code BlockDropsEvent}
     * (creative, wrong tool) still fires {@code BlockDropItemEvent}, with an empty list and after
     * the block is gone, as Paper does, and then pops the experience the plugins left in {@code
     * BlockBreakEvent#getExpToDrop} (Paper pops it for every removed block, whatever the game mode,
     * the tool or {@code isDropItems}; NeoForge pops nothing on these paths). A break whose drops
     * path ran has already cleared {@link #pending}, and NeoForge has popped its experience.
     */
    @Override
    public void afterBreak(BlockPos pos, boolean broken) {
        PendingDrops outcome = pending;
        if (outcome == null) {
            return;
        }
        try {
            if (outcome.pos() != pos.asLong()) {
                return;
            }
            pending = null;
            if (!broken || outcome.player().server.getTickCount() != outcome.tick()) {
                return;
            }
            ServerLevel level = outcome.player().serverLevel();
            if (outcome.dropItems() && dropHook.hasSubscribers()) {
                BlockDropItems payload =
                        new BlockDropItems(
                                bridge.wrap(outcome.player()),
                                outcome.worldKey(),
                                pos.getX(),
                                pos.getY(),
                                pos.getZ(),
                                McBlocks.format(outcome.state()),
                                List.of(),
                                false);
                dropHook.fire(payload);
                if (!payload.cancelled()) {
                    for (var snapshot : payload.addedItems()) {
                        ItemStack stack = convert(snapshot);
                        if (stack != null && !stack.isEmpty()) {
                            level.addFreshEntity(newDrop(level, pos, stack));
                        }
                    }
                }
            }
            // -1: no plugin saw the break event, so there is no amount to pop.
            if (outcome.exp() > 0) {
                outcome.state().getBlock().popExperience(level, pos, outcome.exp());
            }
        } catch (Throwable t) {
            failed("afterBreak", t);
        }
    }

    private void onPlaceDrop(EntityJoinLevelEvent event) {
        try {
            if (event.getEntity() instanceof ItemEntity item
                    && !event.loadedFromDisk()
                    && event.getLevel() instanceof ServerLevel level
                    && PlacementFrames.joining(item, level)) {
                event.setCanceled(true);
            }
        } catch (Throwable t) {
            failed("onPlaceDrop", t);
        }
    }

    private void onPlaceLoot(LivingDropsEvent event) {
        try {
            PlacementFrames.dying(event.getDrops());
        } catch (Throwable t) {
            failed("onPlaceLoot", t);
        }
    }

    private void onPlace(BlockEvent.EntityPlaceEvent event) {
        boolean entered = false;
        try {
            // ADR-028: a mod-cancelled placement reaches plugins only while one asked for it.
            boolean mod = event.isCanceled();
            if (mod ? !placeHook.wantsCancelled() : !placeHook.hasSubscribers()) {
                return;
            }
            if (!realPlayer(event.getEntity())
                    || !(event.getLevel() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return;
            }
            ServerPlayer player = (ServerPlayer) event.getEntity();
            var pos = event.getPos();
            if (takeDown(level, player, event)) {
                return;
            }
            if (!(entered =
                    BridgeReentry.enter(BridgeReentry.Kind.BLOCK_PLACE, level, pos.asLong()))) {
                return;
            }
            PlacementFrames.Frame placement = PlacementFrames.of(player, event.getBlockSnapshot());
            // ADR-064: bone meal is BlockFertilizeEvent or StructureGrowEvent, not a placement.
            if (placement != null
                    && dev.brms.eris.mc1211.platform.BoneMealSupport.replacesPlaceEvent(
                            placement.context())) {
                return;
            }
            BlockPos against =
                    placement != null
                            ? placement.context().getClickedPos()
                            : placedAgainst(level, event);
            net.minecraft.world.item.ItemStack held;
            boolean offHand;
            if (placement != null) {
                held = placement.context().getItemInHand();
                offHand = placement.context().getHand() == InteractionHand.OFF_HAND;
            } else {
                // An event a mod posted on its own: guess from the block.
                held = player.getMainHandItem();
                offHand =
                        !(held.getItem() instanceof net.minecraft.world.item.BlockItem block
                                && block.getBlock() == event.getPlacedBlock().getBlock());
                if (offHand) {
                    held = player.getOffhandItem();
                }
            }
            BlockPlace payload =
                    new BlockPlace(
                            bridge.wrap(player),
                            worldKey(level),
                            captured(event),
                            McBlocks.format(event.getPlacedBlock()),
                            against.getX(),
                            against.getY(),
                            against.getZ(),
                            bridge.itemCodec().snapshot(held),
                            offHand,
                            mod);
            boolean refused = false;
            boolean holding = placement != null && placement.holdUsedStack();
            // Read before the listeners run, so that only their changes are seen as changes.
            int count = held.getCount();
            net.minecraft.core.component.DataComponentPatch patch = held.getComponentsPatch();
            try {
                if (placement != null && !mod) {
                    placement.asking();
                }
                placeHook.fire(payload);
                refused = !mod && payload.cancelled();
                if (placement != null && !mod) {
                    placement.listened(held, count, patch);
                }
            } finally {
                if (holding) {
                    placement.answered(refused);
                }
            }
            if (refused) {
                if (placement != null) {
                    placement.refused();
                }
                event.setCanceled(true);
                if (VetoSettings.blocks) {
                    FinalVerdicts.record(event, FinalVerdicts.CANCEL);
                }
            }
        } catch (Throwable t) {
            failed("onPlace", t);
        } finally {
            if (entered) {
                BridgeReentry.exit();
            }
        }
    }

    /**
     * For a placement a mod posted on its own: NeoForge reports the state placed against, not
     * where, so it is looked for among the neighbours.
     */
    private static BlockPos placedAgainst(ServerLevel level, BlockEvent.EntityPlaceEvent event) {
        BlockPos pos = event.getPos();
        for (Direction side : Direction.values()) {
            if (level.getBlockState(pos.relative(side)) == event.getPlacedAgainst()) {
                return pos.relative(side);
            }
        }
        return pos.below();
    }

    /**
     * What the placement replaced, in capture order; the payload keeps one entry per position. The
     * first entry is the position of the event.
     */
    private static List<BlockPlace.ReplacedBlock> captured(BlockEvent.EntityPlaceEvent event) {
        if (!(event instanceof BlockEvent.EntityMultiPlaceEvent multi)) {
            return List.of(replaced(event.getBlockSnapshot()));
        }
        List<BlockSnapshot> snapshots = multi.getReplacedBlockSnapshots();
        List<BlockPlace.ReplacedBlock> captured = new ArrayList<>(snapshots.size());
        for (BlockSnapshot snapshot : snapshots) {
            captured.add(replaced(snapshot));
        }
        return captured;
    }

    private static BlockPlace.ReplacedBlock replaced(BlockSnapshot snapshot) {
        BlockPos pos = snapshot.getPos();
        return new BlockPlace.ReplacedBlock(
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()),
                McBlocks.format(snapshot.getState()));
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.CauldronChange> cauldron() {
        return levels.cauldron();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.MoistureChange> moisture() {
        return levels.moisture();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.FluidLevelChange> fluidLevel() {
        return levels.fluidLevel();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.SpongeAbsorb> sponge() {
        return levels.sponge();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.SculkBloom> sculkBloom() {
        return levels.sculkBloom();
    }
}
