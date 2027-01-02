// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.EntityDamage;
import dev.brms.eris.bridge.EntityInteract;
import dev.brms.eris.bridge.ExplosionBlocks;
import dev.brms.eris.bridge.GameplayHooks;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PistonMove;
import dev.brms.eris.bridge.PlayerInteract;
import dev.brms.eris.bridge.SignEdit;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.GameplayMixinSupport;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

/**
 * The gameplay hooks of milestone M4. Each family is a NeoForge event listener at {@code LOW}
 * priority (after mods) installed only while a plugin listens ({@link ActivatingHookPoint}); every
 * listener returns at once with no subscriber, when a mod already cancelled, off the server thread
 * or, for player-initiated events, when the actor is not a real player (fake players and machines
 * are skipped until ADR-016's policy API, the safe default). World-driven events (damage,
 * explosion, piston) fire for every source, so mod explosions and mod pistons are covered.
 *
 * <p>Cancel semantics are NeoForge's own, which restore state themselves (verified in 21.1.268):
 * {@code RightClickBlock}/{@code LeftClickBlock} cancel makes {@code ServerPlayerGameMode} return
 * before touching the block and the packet handler resends the clicked and the adjacent block;
 * {@code PistonEvent.Pre} cancel stops {@code PistonBaseBlock#moveBlocks} before any block state
 * changes; {@code LivingIncomingDamageEvent} cancel makes {@code LivingEntity#hurt} return false;
 * {@code ExplosionEvent.Detonate} is not cancellable, so a cancel clears the block list the way
 * CraftBukkit's cancelled {@code EntityExplodeEvent} leaves the blocks alone.
 *
 * <p>ADR-028: the block/item and entity interaction, damage and piston listeners are registered
 * with {@code receiveCanceled=true}; a mod-cancelled event reaches only plugins that asked for it
 * (payload {@code vetoed}), and nothing a plugin writes to it is applied. For {@code
 * RightClickBlock}/{@code LeftClickBlock} the veto is the cancel flag only, never {@code
 * useBlock}/{@code useItem}. The explosion listener stays {@code receiveCanceled=false}: {@code
 * Detonate} is not cancellable.
 */
final class ErisGameplayHooks implements GameplayHooks, GameplayMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<PlayerInteract> interact;
    private final SimpleHookPoint<EntityInteract> interactEntity;
    private final SimpleHookPoint<EntityDamage> damage;
    private final SimpleHookPoint<ExplosionBlocks> explosion;
    private final SimpleHookPoint<PistonMove> piston;
    private final SimpleHookPoint<SignEdit> sign;
    private final ActivatingHookPoint<PlayerInteract> interactActive;
    private final ActivatingHookPoint<EntityInteract> interactEntityActive;
    private final ActivatingHookPoint<EntityDamage> damageActive;
    private final ActivatingHookPoint<ExplosionBlocks> explosionActive;
    private final ActivatingHookPoint<PistonMove> pistonActive;
    private final ActivatingHookPoint<SignEdit> signActive;
    private final Consumer<PlayerInteractEvent.RightClickBlock> rightBlockListener =
            this::onRightClickBlock;
    private final Consumer<PlayerInteractEvent.LeftClickBlock> leftBlockListener =
            this::onLeftClickBlock;
    private final Consumer<PlayerInteractEvent.RightClickItem> rightItemListener =
            this::onRightClickItem;
    private final Consumer<PlayerInteractEvent.EntityInteract> entityListener =
            this::onEntityInteract;
    private final Consumer<PlayerInteractEvent.EntityInteractSpecific> entityAtListener =
            this::onEntityInteractSpecific;
    private final Consumer<LivingIncomingDamageEvent> damageListener = this::onDamage;
    private final Consumer<ExplosionEvent.Detonate> explosionListener = this::onDetonate;
    private final Consumer<PistonEvent.Pre> pistonListener = this::onPiston;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean interactOn;
    private boolean interactEntityOn;
    private boolean damageOn;
    private boolean explosionOn;
    private boolean pistonOn;
    private boolean signOn;
    private boolean closed;

    ErisGameplayHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.interact = new SimpleHookPoint<>("gameplay.interact", logger);
        this.interactEntity = new SimpleHookPoint<>("gameplay.interactEntity", logger);
        this.damage = new SimpleHookPoint<>("gameplay.damage", logger);
        this.explosion = new SimpleHookPoint<>("gameplay.explosion", logger);
        this.piston = new SimpleHookPoint<>("gameplay.piston", logger);
        this.sign = new SimpleHookPoint<>("gameplay.sign", logger);
        this.interactActive = new ActivatingHookPoint<>(interact, this::sync);
        this.interactEntityActive = new ActivatingHookPoint<>(interactEntity, this::sync);
        this.damageActive = new ActivatingHookPoint<>(damage, this::sync);
        this.explosionActive = new ActivatingHookPoint<>(explosion, this::sync);
        this.pistonActive = new ActivatingHookPoint<>(piston, this::sync);
        this.signActive = new ActivatingHookPoint<>(sign, this::sync);
    }

    // receiveCanceled=true only for the hooks that relay a mod's veto to plugins (ADR-028).
    private <T extends net.neoforged.bus.api.Event> void toggle(
            boolean want,
            boolean on,
            Class<T> type,
            Consumer<T> listener,
            boolean receiveCanceled) {
        if (want && !on) {
            NeoForge.EVENT_BUS.addListener(EventPriority.LOW, receiveCanceled, type, listener);
        } else if (!want && on) {
            NeoForge.EVENT_BUS.unregister(listener);
        }
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        boolean wantInteract = interact.hasSubscribers();
        toggle(
                wantInteract,
                interactOn,
                PlayerInteractEvent.RightClickBlock.class,
                rightBlockListener,
                true);
        toggle(
                wantInteract,
                interactOn,
                PlayerInteractEvent.LeftClickBlock.class,
                leftBlockListener,
                true);
        toggle(
                wantInteract,
                interactOn,
                PlayerInteractEvent.RightClickItem.class,
                rightItemListener,
                true);
        interactOn = wantInteract;
        boolean wantEntity = interactEntity.hasSubscribers();
        toggle(
                wantEntity,
                interactEntityOn,
                PlayerInteractEvent.EntityInteract.class,
                entityListener,
                true);
        toggle(
                wantEntity,
                interactEntityOn,
                PlayerInteractEvent.EntityInteractSpecific.class,
                entityAtListener,
                true);
        interactEntityOn = wantEntity;
        boolean wantDamage = damage.hasSubscribers();
        toggle(wantDamage, damageOn, LivingIncomingDamageEvent.class, damageListener, true);
        damageOn = wantDamage;
        boolean wantExplosion = explosion.hasSubscribers();
        // Detonate is not cancellable (ADR-028 row 12): receiveCanceled=false, stated explicitly.
        toggle(wantExplosion, explosionOn, ExplosionEvent.Detonate.class, explosionListener, false);
        explosionOn = wantExplosion;
        boolean wantPiston = piston.hasSubscribers();
        toggle(wantPiston, pistonOn, PistonEvent.Pre.class, pistonListener, true);
        pistonOn = wantPiston;
        boolean wantSign = sign.hasSubscribers();
        if (wantSign != signOn) {
            GameplayMixinSupport.handler(wantSign ? this : null);
            signOn = wantSign;
        }
    }

    synchronized void close() {
        closed = true;
        if (interactOn) {
            NeoForge.EVENT_BUS.unregister(rightBlockListener);
            NeoForge.EVENT_BUS.unregister(leftBlockListener);
            NeoForge.EVENT_BUS.unregister(rightItemListener);
        }
        if (interactEntityOn) {
            NeoForge.EVENT_BUS.unregister(entityListener);
            NeoForge.EVENT_BUS.unregister(entityAtListener);
        }
        if (damageOn) {
            NeoForge.EVENT_BUS.unregister(damageListener);
        }
        if (explosionOn) {
            NeoForge.EVENT_BUS.unregister(explosionListener);
        }
        if (pistonOn) {
            NeoForge.EVENT_BUS.unregister(pistonListener);
        }
        if (signOn) {
            GameplayMixinSupport.handler(null);
        }
        interactOn = interactEntityOn = damageOn = explosionOn = pistonOn = signOn = false;
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris gameplay hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    @Override
    public HookPoint<PlayerInteract> interact() {
        return interactActive;
    }

    @Override
    public HookPoint<EntityInteract> interactEntity() {
        return interactEntityActive;
    }

    @Override
    public HookPoint<EntityDamage> damage() {
        return damageActive;
    }

    @Override
    public HookPoint<ExplosionBlocks> explosion() {
        return explosionActive;
    }

    @Override
    public HookPoint<PistonMove> piston() {
        return pistonActive;
    }

    @Override
    public HookPoint<SignEdit> signEdit() {
        return signActive;
    }

    private static boolean realPlayer(Object actor) {
        return actor instanceof ServerPlayer && !(actor instanceof FakePlayer);
    }

    private static String worldKey(Level level) {
        return level.dimension().location().toString();
    }

    private static BlockSide side(Direction direction) {
        return switch (direction) {
            case DOWN -> BlockSide.DOWN;
            case UP -> BlockSide.UP;
            case NORTH -> BlockSide.NORTH;
            case SOUTH -> BlockSide.SOUTH;
            case WEST -> BlockSide.WEST;
            case EAST -> BlockSide.EAST;
        };
    }

    private ItemSnapshot item(ServerPlayer player, InteractionHand hand) {
        return bridge.itemCodec().snapshot(player.getItemInHand(hand));
    }

    // --- Interact ---------------------------------------------------------------------------

    /**
     * What a plugin changed about an interaction: {@code newBlock} and {@code newItem} are a deny
     * the plugin added (a deny a mod seeded is not the plugin's), {@code bothDenied} is whether the
     * final result denies both halves.
     */
    @FunctionalInterface
    private interface InteractApply {
        void accept(boolean newBlock, boolean newItem, boolean bothDenied);
    }

    /** NeoForge's tri-state as the bridge's: DEFAULT is "no answer yet" (ADR-031 Amendment B). */
    private static Tri tri(TriState state) {
        return switch (state) {
            case TRUE -> Tri.TRUE;
            case FALSE -> Tri.FALSE;
            case DEFAULT -> Tri.UNDEFINED;
        };
    }

    private void fireInteract(
            ServerPlayer player,
            PlayerInteract.Kind kind,
            net.minecraft.core.BlockPos pos,
            Direction face,
            InteractionHand hand,
            boolean mod,
            Tri seedBlock,
            Tri seedItem,
            InteractApply apply) {
        ServerLevel level = player.serverLevel();
        PlayerInteract payload =
                new PlayerInteract(
                        bridge.wrap(player),
                        kind,
                        worldKey(level),
                        Optional.ofNullable(pos)
                                .map(p -> new BlockCoord(p.getX(), p.getY(), p.getZ())),
                        Optional.ofNullable(face).map(ErisGameplayHooks::side),
                        hand == InteractionHand.OFF_HAND,
                        item(player, hand),
                        mod);
        // Seed from the event, so a plugin sees a mod's earlier deny as a deny (as Paper shows
        // its own) and the Paper binding can keep Bukkit's constructor defaults for DEFAULT.
        payload.useBlockResult(seedBlock);
        payload.useItemResult(seedItem);
        interact.fire(payload);
        if (!mod) {
            // Sticky veto (ADR-028): nothing the plugins wrote is applied to a cancelled event.
            // Only a plugin FALSE is applied: TRUE and DEFAULT are the same to the game, which
            // reads "!= FALSE" (ADR-031 Amendment B), so an ALLOW writes nothing and a mod's
            // seeded deny survives it.
            boolean blockDenied = payload.useBlockResult() == Tri.FALSE;
            boolean itemDenied = payload.useItemResult() == Tri.FALSE;
            apply.accept(
                    blockDenied && seedBlock != Tri.FALSE,
                    itemDenied && seedItem != Tri.FALSE,
                    blockDenied && itemDenied);
        }
    }

    /** ADR-031: a plugin's deny of an interaction survives every later mod listener. */
    private static void recordInteract(PlayerInteractEvent event, int bits) {
        if (VetoSettings.interact) {
            FinalVerdicts.record(event, bits);
        }
    }

    private boolean interactable(PlayerInteractEvent event, boolean mod) {
        // ADR-028: vetoed is the cancel flag only, never useBlock/useItem.
        return (mod ? interact.wantsCancelled() : interact.hasSubscribers())
                && realPlayer(event.getEntity())
                && !event.getLevel().isClientSide()
                && ((ServerPlayer) event.getEntity()).server.isSameThread();
    }

    private void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        try {
            if (!interactable(event, event.isCanceled())) {
                return;
            }
            fireInteract(
                    (ServerPlayer) event.getEntity(),
                    PlayerInteract.Kind.RIGHT_CLICK_BLOCK,
                    event.getPos(),
                    event.getFace(),
                    event.getHand(),
                    event.isCanceled(),
                    tri(event.getUseBlock()),
                    tri(event.getUseItem()),
                    (newBlock, newItem, both) -> {
                        if (both && (newBlock || newItem)) {
                            event.setCanceled(true);
                            recordInteract(event, FinalVerdicts.CANCEL);
                        } else {
                            int bits = 0;
                            if (newBlock) {
                                event.setUseBlock(TriState.FALSE);
                                bits |= FinalVerdicts.USE_BLOCK_DENIED;
                            }
                            if (newItem) {
                                event.setUseItem(TriState.FALSE);
                                bits |= FinalVerdicts.USE_ITEM_DENIED;
                            }
                            recordInteract(event, bits);
                        }
                    });
        } catch (Throwable t) {
            failed("onRightClickBlock", t);
        }
    }

    private void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        try {
            if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START
                    || !interactable(event, event.isCanceled())) {
                return;
            }
            fireInteract(
                    (ServerPlayer) event.getEntity(),
                    PlayerInteract.Kind.LEFT_CLICK_BLOCK,
                    event.getPos(),
                    event.getFace(),
                    InteractionHand.MAIN_HAND,
                    event.isCanceled(),
                    tri(event.getUseBlock()),
                    tri(event.getUseItem()),
                    (newBlock, newItem, both) -> {
                        if (both && (newBlock || newItem)) {
                            event.setCanceled(true);
                            recordInteract(event, FinalVerdicts.CANCEL);
                        } else {
                            int bits = 0;
                            if (newBlock) {
                                event.setUseBlock(TriState.FALSE);
                                bits |= FinalVerdicts.USE_BLOCK_DENIED;
                            }
                            if (newItem) {
                                event.setUseItem(TriState.FALSE);
                                bits |= FinalVerdicts.USE_ITEM_DENIED;
                            }
                            recordInteract(event, bits);
                        }
                    });
        } catch (Throwable t) {
            failed("onLeftClickBlock", t);
        }
    }

    private void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        try {
            if (!interactable(event, event.isCanceled())) {
                return;
            }
            fireInteract(
                    (ServerPlayer) event.getEntity(),
                    PlayerInteract.Kind.RIGHT_CLICK_AIR,
                    null,
                    null,
                    event.getHand(),
                    event.isCanceled(),
                    Tri.UNDEFINED,
                    Tri.UNDEFINED,
                    (newBlock, newItem, both) -> {
                        // Only the item acts in the air; cancelling Bukkit's event (both outcomes
                        // denied) or denying the item stops it.
                        if (newItem) {
                            event.setCanceled(true);
                            recordInteract(event, FinalVerdicts.CANCEL);
                        }
                    });
        } catch (Throwable t) {
            failed("onRightClickItem", t);
        }
    }

    // --- Entity interaction -----------------------------------------------------------------

    /**
     * Fires the entity-interaction hook. Returns true when the event must be cancelled because a
     * plugin cancelled it; a mod-cancelled event (ADR-028) only reaches plugins that asked for it
     * and never changes the outcome.
     */
    private boolean fireEntityInteract(
            PlayerInteractEvent event, Entity target, Vec3d at, boolean mod) {
        // A mod that has a player use an entity while a chunk is promoted (ADR-071 I4 test).
        if (PromotionGuard.active()) {
            return false;
        }
        if (mod ? !interactEntity.wantsCancelled() : !interactEntity.hasSubscribers()) {
            return false;
        }
        if (!realPlayer(event.getEntity()) || event.getLevel().isClientSide()) {
            return false;
        }
        ServerPlayer player = (ServerPlayer) event.getEntity();
        if (!player.server.isSameThread()) {
            return false;
        }
        EntityInteract payload =
                new EntityInteract(
                        bridge.wrap(player),
                        bridge.entity(target),
                        event.getHand() == InteractionHand.OFF_HAND,
                        Optional.ofNullable(at),
                        item(player, event.getHand()),
                        mod);
        interactEntity.fire(payload);
        return !mod && payload.cancelled();
    }

    private void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        try {
            if (fireEntityInteract(event, event.getTarget(), null, event.isCanceled())) {
                event.setCanceled(true);
                recordInteract(event, FinalVerdicts.CANCEL);
            }
        } catch (Throwable t) {
            failed("onEntityInteract", t);
        }
    }

    private void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        try {
            var local = event.getLocalPos();
            if (fireEntityInteract(
                    event,
                    event.getTarget(),
                    new Vec3d(local.x, local.y, local.z),
                    event.isCanceled())) {
                event.setCanceled(true);
                recordInteract(event, FinalVerdicts.CANCEL);
            }
        } catch (Throwable t) {
            failed("onEntityInteractSpecific", t);
        }
    }

    // --- Damage -----------------------------------------------------------------------------

    private void onDamage(LivingIncomingDamageEvent event) {
        boolean entered = false;
        try {
            // ADR-028: a mod-cancelled hit reaches plugins only while one asked for it.
            boolean mod = event.isCanceled();
            if (mod ? !damage.wantsCancelled() : !damage.hasSubscribers()) {
                return;
            }
            LivingEntity victim = event.getEntity();
            if (victim.level().isClientSide()
                    || !(victim.level() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return;
            }
            if (!(entered = BridgeReentry.enter(BridgeReentry.Kind.ENTITY_DAMAGE, victim, 0L))) {
                return;
            }
            DamageSource source = event.getSource();
            Entity direct = source.getDirectEntity();
            Entity causing = source.getEntity();
            EntityDamage payload =
                    new EntityDamage(
                            bridge.living(victim),
                            source.typeHolder()
                                    .unwrapKey()
                                    .map(k -> k.location().toString())
                                    .orElse("minecraft:generic"),
                            Optional.ofNullable(direct).map(bridge::entity),
                            Optional.ofNullable(causing).map(bridge::entity),
                            event.getAmount(),
                            mod);
            PromotionGuard.fire(damage, payload);
            if (mod) {
                // Sticky veto: neither the amount nor an un-cancel is applied.
                return;
            }
            if (payload.cancelled()) {
                event.setCanceled(true);
                if (VetoSettings.entities) {
                    FinalVerdicts.record(event, FinalVerdicts.CANCEL);
                }
            } else if (payload.amount() != event.getAmount()) {
                float planned = (float) payload.amount();
                event.setAmount(planned);
                // ADR-031 A.1: only a real edit is recorded, so a mod's own change stands when the
                // plugin left the amount alone.
                if (VetoSettings.valueDamage) {
                    FinalVerdicts.recordAmount(event, planned);
                }
            }
        } catch (Throwable t) {
            failed("onDamage", t);
        } finally {
            if (entered) {
                BridgeReentry.exit();
            }
        }
    }

    // --- Explosion --------------------------------------------------------------------------

    private void onDetonate(ExplosionEvent.Detonate event) {
        try {
            if (!explosion.hasSubscribers()
                    || !(event.getLevel() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return;
            }
            var explosionObject = event.getExplosion();
            List<net.minecraft.core.BlockPos> toBlow = explosionObject.getToBlow();
            List<BlockCoord> blocks = new ArrayList<>(toBlow.size());
            for (net.minecraft.core.BlockPos pos : toBlow) {
                blocks.add(new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
            }
            var center = explosionObject.center();
            Entity source = explosionObject.getDirectSourceEntity();
            ExplosionBlocks payload =
                    new ExplosionBlocks(
                            worldKey(level),
                            center.x,
                            center.y,
                            center.z,
                            Optional.ofNullable(source).map(bridge::entity),
                            blocks,
                            explosionObject.getBlockInteraction()
                                            == net.minecraft.world.level.Explosion.BlockInteraction
                                                    .DESTROY
                                    ? 1.0F / Math.max(0.0001F, explosionObject.radius())
                                    : 1.0F);
            PromotionGuard.fire(explosion, payload);
            if (payload.cancelled()) {
                toBlow.clear();
                if (VetoSettings.world) {
                    FinalVerdicts.record(event, FinalVerdicts.CLEAR_BLOCKS);
                }
                return;
            }
            if (payload.blocks().size() != toBlow.size()) {
                Set<Long> kept = new HashSet<>();
                for (BlockCoord pos : payload.blocks()) {
                    kept.add(net.minecraft.core.BlockPos.asLong(pos.x(), pos.y(), pos.z()));
                }
                if (VetoSettings.valueWorld) {
                    // ADR-031 A.1 (V4): the snapshot of what the plugin removed, allocated on the
                    // edit path only.
                    long[] removed = new long[toBlow.size()];
                    int count = 0;
                    for (net.minecraft.core.BlockPos pos : toBlow) {
                        if (!kept.contains(pos.asLong())) {
                            removed[count++] = pos.asLong();
                        }
                    }
                    removed = java.util.Arrays.copyOf(removed, count);
                    java.util.Arrays.sort(removed);
                    if (count != 0) {
                        FinalVerdicts.recordValue(event, FinalVerdicts.SET_BLOCKS, removed);
                    }
                }
                toBlow.removeIf(pos -> !kept.contains(pos.asLong()));
            }
        } catch (Throwable t) {
            failed("onDetonate", t);
        }
    }

    // --- Piston -----------------------------------------------------------------------------

    private void onPiston(PistonEvent.Pre event) {
        try {
            // ADR-028: a mod-cancelled move reaches plugins only while one asked for it.
            boolean mod = event.isCanceled();
            if ((mod ? !piston.wantsCancelled() : !piston.hasSubscribers())
                    || PromotionGuard.active()) {
                return;
            }
            if (!(event.getLevel() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return;
            }
            boolean extending = event.getPistonMoveType().isExtend;
            net.minecraft.core.BlockPos pos = event.getPos();
            List<BlockCoord> moved = new ArrayList<>();
            // The same resolver the piston uses; it only reads. A retracting piston moves blocks
            // only when it is the vanilla sticky piston (a mod's sticky piston reports none).
            PistonStructureResolver resolver =
                    new PistonStructureResolver(level, pos, event.getDirection(), extending);
            if (extending
                    || level.getBlockState(pos)
                            .is(net.minecraft.world.level.block.Blocks.STICKY_PISTON)) {
                if (resolver.resolve()) {
                    for (net.minecraft.core.BlockPos moving : resolver.getToPush()) {
                        moved.add(new BlockCoord(moving.getX(), moving.getY(), moving.getZ()));
                    }
                }
            }
            PistonMove payload =
                    new PistonMove(
                            worldKey(level),
                            new BlockCoord(pos.getX(), pos.getY(), pos.getZ()),
                            side(event.getDirection()),
                            extending,
                            moved,
                            mod);
            piston.fire(payload);
            if (!mod && payload.cancelled()) {
                event.setCanceled(true);
                if (VetoSettings.blocks) {
                    FinalVerdicts.record(event, FinalVerdicts.CANCEL);
                }
            }
        } catch (Throwable t) {
            failed("onPiston", t);
        }
    }

    // --- Sign (Mixin) -----------------------------------------------------------------------

    @Override
    public List<String> sign(
            ServerPlayer player,
            net.minecraft.core.BlockPos pos,
            boolean front,
            List<String> lines) {
        try {
            if (!sign.hasSubscribers() || !realPlayer(player)) {
                return null;
            }
            SignEdit payload =
                    new SignEdit(
                            bridge.wrap(player),
                            worldKey(player.serverLevel()),
                            new BlockCoord(pos.getX(), pos.getY(), pos.getZ()),
                            front,
                            lines);
            sign.fire(payload);
            if (payload.cancelled()) {
                return List.of();
            }
            return payload.linesJson().orElse(null);
        } catch (Throwable t) {
            failed("sign", t);
            return null;
        }
    }
}
