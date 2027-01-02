// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BodyArrows;
import dev.brms.eris.bridge.CrossbowLoad;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ProjectileLaunch;
import dev.brms.eris.bridge.ReadyArrow;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.ShotMixinSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * The shot hooks of ADR-071 track I3. A switch of {@link ShotMixinSupport} is on only while a
 * plugin listens to its hook. Machine players are never asked about (ADR-016).
 */
final class ErisShotHooks implements ShotMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final System.Logger logger;
    private final SimpleHookPoint<ProjectileLaunch> launch;
    private final SimpleHookPoint<ReadyArrow> readyArrow;
    private final SimpleHookPoint<CrossbowLoad> loadCrossbow;
    private final SimpleHookPoint<BodyArrows> bodyArrows;
    private final ActivatingHookPoint<ProjectileLaunch> launchActive;
    private final ActivatingHookPoint<ReadyArrow> readyActive;
    private final ActivatingHookPoint<CrossbowLoad> loadActive;
    private final ActivatingHookPoint<BodyArrows> bodyActive;
    private final Consumer<PlayerEvent.Clone> cloneListener = this::onClone;
    // Server thread: the reset of a respawn writes what was already asked about.
    private boolean resetting;
    private boolean failed;
    // Guarded by this.
    private boolean cloneRegistered;
    private boolean closed;

    ErisShotHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.logger = logger;
        this.launch = new SimpleHookPoint<>("player.items.launch", logger);
        this.readyArrow = new SimpleHookPoint<>("player.items.readyArrow", logger);
        this.loadCrossbow = new SimpleHookPoint<>("player.items.loadCrossbow", logger);
        this.bodyArrows = new SimpleHookPoint<>("entity.combat.bodyArrows", logger);
        this.launchActive = new ActivatingHookPoint<>(launch, this::sync);
        this.readyActive = new ActivatingHookPoint<>(readyArrow, this::sync);
        this.loadActive = new ActivatingHookPoint<>(loadCrossbow, this::sync);
        this.bodyActive = new ActivatingHookPoint<>(bodyArrows, this::sync);
    }

    HookPoint<ProjectileLaunch> launch() {
        return launchActive;
    }

    HookPoint<ReadyArrow> readyArrow() {
        return readyActive;
    }

    HookPoint<CrossbowLoad> loadCrossbow() {
        return loadActive;
    }

    HookPoint<BodyArrows> bodyArrows() {
        return bodyActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        ShotMixinSupport.set(
                launch.hasSubscribers() ? this : null,
                readyArrow.hasSubscribers() ? this : null,
                loadCrossbow.hasSubscribers() ? this : null,
                bodyArrows.hasSubscribers() ? this : null);
        boolean respawns = bodyArrows.hasSubscribers();
        if (respawns != cloneRegistered) {
            cloneRegistered = respawns;
            if (respawns) {
                NeoForge.EVENT_BUS.addListener(PlayerEvent.Clone.class, cloneListener);
            } else {
                NeoForge.EVENT_BUS.unregister(cloneListener);
            }
        }
    }

    synchronized void close() {
        closed = true;
        ShotMixinSupport.clear(this);
        if (cloneRegistered) {
            cloneRegistered = false;
            NeoForge.EVENT_BUS.unregister(cloneListener);
        }
    }

    /** Whether nothing is asked about what {@code entity} does here and now. */
    private boolean silent(Entity entity) {
        return entity instanceof FakePlayer
                || entity.level().isClientSide()
                || !server.isSameThread()
                || PromotionGuard.active();
    }

    @Override
    public ShotMixinSupport.Launch launch(
            Player shooter,
            Entity projectile,
            ItemStack stack,
            InteractionHand hand,
            boolean elytraBoost) {
        McEntity made = null;
        ProjectileLaunch payload = null;
        try {
            if (!(shooter instanceof ServerPlayer player) || silent(player)) {
                return ShotMixinSupport.Launch.GO;
            }
            boolean held = player.getItemInHand(hand) == stack;
            EntityBridge wrapper = bridge.entity(projectile);
            made = (McEntity) wrapper;
            // In no world yet: the wrapper must keep it for as long as plugins see it.
            made.hold(projectile);
            payload =
                    new ProjectileLaunch(
                            (PlayerBridge) bridge.entity(player),
                            wrapper,
                            liveStack(player, stack),
                            true,
                            elytraBoost,
                            hand == InteractionHand.OFF_HAND);
            launch.fire(payload);
            // A handler that takes away what was asked about refuses the launch: the thrower
            // left, the projectile is gone, or the item to be used up is no longer the one held.
            if (payload.cancelled()
                    || PluginSpawnRefusal.gone(player)
                    || projectile.isRemoved()
                    || payload.consume()
                            && (stack.isEmpty() || held && player.getItemInHand(hand) != stack)) {
                return ShotMixinSupport.Launch.REFUSED;
            }
            return payload.consume() ? ShotMixinSupport.Launch.GO : ShotMixinSupport.Launch.KEEP;
        } catch (Throwable t) {
            failed("launch", t);
            // A refusal already given stands.
            return payload != null && payload.cancelled()
                    ? ShotMixinSupport.Launch.REFUSED
                    : ShotMixinSupport.Launch.GO;
        } finally {
            if (made != null) {
                made.release();
            }
        }
    }

    @Override
    public boolean ready(Player shooter, ItemStack weapon, ItemStack arrow) {
        try {
            if (!(shooter instanceof ServerPlayer player) || silent(player)) {
                return true;
            }
            // Kicked by the handler asked about an earlier stack: no further question.
            if (PluginSpawnRefusal.gone(player)) {
                return false;
            }
            int slot = slotOf(player, arrow);
            InteractionHand hand = handOf(player, weapon);
            ReadyArrow payload =
                    new ReadyArrow(
                            (PlayerBridge) bridge.entity(player),
                            bridge.itemCodec().snapshot(weapon),
                            bridge.itemCodec().snapshot(arrow));
            readyArrow.fire(payload);
            // A handler that took the weapon or the arrow away leaves nothing to shoot.
            return !payload.cancelled()
                    && !PluginSpawnRefusal.gone(player)
                    && !arrow.isEmpty()
                    && (slot < 0 || player.getInventory().getItem(slot) == arrow)
                    && (hand == null || player.getItemInHand(hand) == weapon);
        } catch (Throwable t) {
            failed("arrow choice", t);
            return true;
        }
    }

    @Override
    public boolean load(LivingEntity shooter, ItemStack crossbow, BooleanSupplier load) {
        boolean consume = true;
        boolean refused = false;
        CrossbowLoad payload = null;
        try {
            if (silent(shooter)) {
                return load.getAsBoolean();
            }
            // The used hand outlives the use: a caller that loads without one names the
            // crossbow's own hand.
            InteractionHand used = shooter.getUsedItemHand();
            InteractionHand other =
                    used == InteractionHand.MAIN_HAND
                            ? InteractionHand.OFF_HAND
                            : InteractionHand.MAIN_HAND;
            InteractionHand hand =
                    shooter.getItemInHand(used) != crossbow
                                    && shooter.getItemInHand(other) == crossbow
                            ? other
                            : used;
            boolean held = shooter.getItemInHand(hand) == crossbow;
            payload =
                    new CrossbowLoad(
                            bridge.living(shooter),
                            bridge.itemCodec().snapshot(crossbow),
                            hand == InteractionHand.OFF_HAND,
                            true);
            loadCrossbow.fire(payload);
            consume = payload.consume();
            // What a handler took away is not loaded: the arrows would go with it.
            refused =
                    payload.cancelled()
                            || shooter.isRemoved()
                            || shooter instanceof Player player && PluginSpawnRefusal.gone(player)
                            || held && shooter.getItemInHand(hand) != crossbow
                            || crossbow.isEmpty()
                            || CrossbowItem.isCharged(crossbow);
        } catch (Throwable t) {
            failed("crossbow load", t);
            refused = payload != null && payload.cancelled();
        }
        if (refused) {
            resync(shooter);
            return false;
        }
        boolean loaded = consume ? load.getAsBoolean() : ShotMixinSupport.loadFree(shooter, load);
        if (!loaded || !consume) {
            resync(shooter);
        }
        // As Paper: a load that used nothing up makes no sound of its end.
        return loaded && consume;
    }

    @Override
    public int arrows(LivingEntity entity, int count) {
        try {
            if (resetting || silent(entity)) {
                return count;
            }
            int old = entity.getArrowCount();
            BodyArrows payload = new BodyArrows(bridge.living(entity), old, count, false);
            bodyArrows.fire(payload);
            return payload.cancelled() ? old : payload.newCount();
        } catch (Throwable t) {
            failed("arrow count", t);
            return count;
        }
    }

    /**
     * Paper keeps the player object and resets it at a respawn after a death, and reports the
     * arrows that go with it. A refusal or an edit is written to the new body.
     */
    private void onClone(PlayerEvent.Clone event) {
        try {
            if (!event.isWasDeath()
                    || !(event.getOriginal() instanceof ServerPlayer old)
                    || !(event.getEntity() instanceof ServerPlayer next)
                    || silent(next)) {
                return;
            }
            int had = old.getArrowCount();
            BodyArrows payload = new BodyArrows(bridge.living(old), had, 0, true);
            bodyArrows.fire(payload);
            int keeps = payload.cancelled() ? had : payload.newCount();
            if (keeps != next.getArrowCount()) {
                resetting = true;
                try {
                    next.setArrowCount(keeps);
                } finally {
                    resetting = false;
                }
            }
        } catch (Throwable t) {
            failed("arrow reset", t);
        }
    }

    private static void resync(LivingEntity shooter) {
        if (shooter instanceof Player player) {
            PluginSpawnRefusal.resync(player);
        }
    }

    private static int slotOf(ServerPlayer player, ItemStack stack) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (player.getInventory().getItem(slot) == stack) {
                return slot;
            }
        }
        return -1;
    }

    private static InteractionHand handOf(ServerPlayer player, ItemStack stack) {
        for (InteractionHand hand : InteractionHand.values()) {
            if (player.getItemInHand(hand) == stack) {
                return hand;
            }
        }
        return null;
    }

    /** A view of the thrown stack itself, in its slot when it has one. */
    private LiveStack liveStack(ServerPlayer player, ItemStack stack) {
        int slot = slotOf(player, stack);
        if (slot >= 0) {
            McInventory home = (McInventory) bridge.wrap(player).inventory();
            return McLiveStack.inPlace(bridge, home, slot, stack, stack.getItem());
        }
        McInventory loose = McInventory.ofContainer(bridge, new SimpleContainer(stack), null);
        return McLiveStack.inPlace(bridge, loose, 0, stack, stack.getItem());
    }

    private void failed(String what, Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }
}
