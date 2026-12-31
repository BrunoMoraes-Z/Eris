// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.DeathMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.LivingEntityAccess;
import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The death hook of ADR-044 section 4, one event for each death. {@code LivingDeathEvent} at {@code
 * LOWEST} only records it; the event fires when the game is about to add the drops ({@code
 * LivingDropsMixin}), or at the end of the tick without drops. The plugins' edits are applied to
 * the very item entities the game is about to add.
 */
final class ErisDeathHooks implements DeathMixinSupport.Drops {

    /** A death whose drops are not known yet. The entity is held until the hook ran. */
    private record Death(
            LivingDeathEvent event,
            LivingEntity entity,
            ServerLevel level,
            double x,
            double y,
            double z,
            String damageType,
            LivingEntityBridge bridge,
            Optional<EntityBridge> killer) {}

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final System.Logger logger;
    private final SimpleHookPoint<EntityDeath> hook;
    private final ActivatingHookPoint<EntityDeath> active;
    // Main-thread only. Nests: a listener may kill another entity.
    private final List<Death> pending = new ArrayList<>(2);
    private final Consumer<LivingDeathEvent> deathListener = this::onDeath;
    private final Consumer<ServerTickEvent.Post> tickListener = this::onTickEnd;
    private boolean warned;
    private final StackBuilder unbuildable;
    // Guarded by this.
    private boolean closed;

    ErisDeathHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.logger = logger;
        this.unbuildable = new StackBuilder(bridge, logger);
        this.hook = new SimpleHookPoint<>("entity.death", logger);
        this.active = new ActivatingHookPoint<>(hook, this::sync);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, false, LivingDeathEvent.class, deathListener);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, false, ServerTickEvent.Post.class, tickListener);
    }

    HookPoint<EntityDeath> death() {
        return active;
    }

    private synchronized void sync() {
        if (!closed) {
            DeathMixinSupport.set(hook.hasSubscribers() ? this : null);
        }
    }

    synchronized void close() {
        closed = true;
        DeathMixinSupport.clear(this);
        NeoForge.EVENT_BUS.unregister(deathListener);
        NeoForge.EVENT_BUS.unregister(tickListener);
        pending.clear();
    }

    private void onDeath(LivingDeathEvent event) {
        if (!hook.hasSubscribers() || PromotionGuard.active()) {
            return;
        }
        LivingEntity entity = event.getEntity();
        if (entity instanceof ServerPlayer && !(entity instanceof FakePlayer)) {
            return;
        }
        // For these the game does nothing. A fake player's death runs whatever its state.
        if (!(entity instanceof ServerPlayer)
                && (entity.isRemoved() || ((LivingEntityAccess) entity).eris$dead())) {
            return;
        }
        if (!(entity.level() instanceof ServerLevel)) {
            return;
        }
        if (server.isSameThread()) {
            pending.add(record(event, entity));
        } else {
            // Off the server thread there is no record to match: without drops, later (ADR-009).
            server.execute(() -> fire(record(event, entity), null));
        }
    }

    private Death record(LivingDeathEvent event, LivingEntity entity) {
        DamageSource source = event.getSource();
        String damageType =
                source.typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("unknown");
        Entity killer = source.getEntity();
        return new Death(
                event,
                entity,
                (ServerLevel) entity.level(),
                entity.getX(),
                entity.getY(),
                entity.getZ(),
                damageType,
                bridge.living(entity),
                killer == null ? Optional.empty() : Optional.of(bridge.entity(killer)));
    }

    @Override
    public void dropping(LivingEntity entity, Collection<ItemEntity> drops, boolean cancelled) {
        if (!server.isSameThread()) {
            return;
        }
        for (int i = pending.size() - 1; i >= 0; i--) {
            if (pending.get(i).entity() == entity) {
                fire(pending.remove(i), cancelled ? null : drops);
                return;
            }
        }
    }

    private void onTickEnd(ServerTickEvent.Post event) {
        if (pending.isEmpty()) {
            return;
        }
        // A handler may kill another entity, which records and may fire while these do.
        List<Death> due = new ArrayList<>(pending);
        pending.clear();
        for (Death death : due) {
            fire(death, null);
        }
    }

    /**
     * @param drops the collection the game is about to add, or null when it adds none
     */
    private void fire(Death death, Collection<ItemEntity> drops) {
        // A listener after ours cancelled it: the death did not happen.
        if (death.event().isCanceled() || !hook.hasSubscribers()) {
            return;
        }
        ServerLevel level = death.level();
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            ItemEntity[] items =
                    drops == null ? new ItemEntity[0] : drops.toArray(new ItemEntity[0]);
            DeathDrops payload =
                    new DeathDrops(
                            items.length,
                            index -> bridge.itemCodec().snapshot(items[index].getItem()));
            hook.fire(new EntityDeath(death.bridge(), death.damageType(), death.killer(), payload));
            if (payload.edited()) {
                apply(death, items, drops, payload);
            }
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris death hook failed; the drops fall as the game has them: " + t);
            }
        } finally {
            level.captureBlockSnapshots = capturing;
            // The bridge object only holds the entity weakly, and it may have left the world.
            Reference.reachabilityFence(death.entity());
        }
    }

    /**
     * Every stack is converted before anything is touched. One that cannot be built is skipped with
     * a WARN (a replacement then leaves the game's stack), and the other edits still apply: giving
     * up on all of them would lose what a plugin took for itself and left to this list.
     */
    private void apply(
            Death death, ItemEntity[] items, Collection<ItemEntity> drops, DeathDrops edits) {
        ItemStack[] replaced = new ItemStack[items.length];
        boolean[] removed = new boolean[items.length];
        for (int i = 0; i < items.length; i++) {
            removed[i] = edits.isRemoved(i);
            ItemSnapshot replacement = removed[i] ? null : edits.replacement(i);
            if (replacement != null) {
                replaced[i] = unbuildable.onto(replacement, items[i].getItem());
                removed[i] = replaced[i] != null && replaced[i].isEmpty();
            }
        }
        List<ItemStack> added = new ArrayList<>();
        for (ItemSnapshot snapshot : edits.addedItems()) {
            ItemStack stack = unbuildable.build(snapshot);
            if (stack != null && !stack.isEmpty()) {
                added.add(stack);
            }
        }
        // Removals first: they are all that a collection could refuse.
        for (int i = 0; i < items.length; i++) {
            if (removed[i]) {
                removeSame(drops, items[i]);
            }
        }
        for (int i = 0; i < items.length; i++) {
            if (!removed[i] && replaced[i] != null) {
                items[i].setItem(replaced[i]);
            }
        }
        for (ItemStack stack : added) {
            ItemEntity entity =
                    new ItemEntity(death.level(), death.x(), death.y(), death.z(), stack);
            entity.setDefaultPickUpDelay();
            if (drops == null) {
                death.level().addFreshEntity(entity);
            } else {
                drops.add(entity);
            }
        }
    }

    private static void removeSame(Collection<ItemEntity> drops, ItemEntity gone) {
        for (var each = drops.iterator(); each.hasNext(); ) {
            if (each.next() == gone) {
                each.remove();
                return;
            }
        }
    }
}
