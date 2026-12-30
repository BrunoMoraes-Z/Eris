// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.entity.ProjectileCollideEvent;
import dev.brms.eris.bridge.AreaEffectCloudBridge;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.CloudPotion;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityShootBow;
import dev.brms.eris.bridge.ExpBottle;
import dev.brms.eris.bridge.LingeringSplash;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PotionSplash;
import dev.brms.eris.bridge.ProjectileHit;
import dev.brms.eris.bridge.ProjectileImpact;
import dev.brms.eris.bridge.TargetHit;
import dev.brms.eris.bridge.WaterSplash;
import dev.brms.eris.bridge.WorldBridge;
import io.papermc.paper.event.block.TargetHitEvent;
import io.papermc.paper.event.entity.WaterBottleSplashEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ThrownExpBottle;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.entity.LingeringPotionSplashEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * {@code ProjectileHitEvent}, {@code EntityShootBowEvent} and the two potion events (ADR-065), and
 * {@code TargetHitEvent}, {@code ExpBottleEvent} and {@code WaterBottleSplashEvent} (ADR-071). The
 * last one is a {@code PotionSplashEvent} too, as on Paper, so its listeners receive it.
 */
@SuppressWarnings("deprecation") // ProjectileCollideEvent, which Paper still fires
final class ProjectileEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    ProjectileEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    /** What was hit, as the Bukkit constructors take it: an entity, or a block and its face. */
    private record Hit(Entity entity, Block block, BlockFace face) {}

    private Hit hit(ProjectileImpact impact) {
        if (impact.entity().isPresent()) {
            return new Hit(server.objects().entity(impact.entity().get()), null, null);
        }
        BlockRef ref = impact.block().orElseThrow();
        ErisWorld world = server.objects().worldByKey(ref.worldKey());
        Block block =
                world == null
                        ? null
                        : world.getBlockAt(ref.pos().x(), ref.pos().y(), ref.pos().z());
        return new Hit(null, block, BlockFace.valueOf(impact.face().orElseThrow().name()));
    }

    /**
     * As Paper's {@code callProjectileHitEvent}: an entity is first offered to the deprecated
     * {@code ProjectileCollideEvent}, whose cancel is the initial state of the hit.
     */
    void onHit(ProjectileHit hook) {
        boolean collide = manager.hasListeners(ProjectileCollideEvent.class);
        boolean hits = manager.hasListeners(ProjectileHitEvent.class);
        if (!collide && !hits) {
            return;
        }
        if (!(server.objects().entity(hook.projectile()) instanceof Projectile projectile)) {
            return;
        }
        Hit hit = hit(hook.impact());
        boolean cancelled = false;
        if (collide && hit.entity() != null) {
            ProjectileCollideEvent event = new ProjectileCollideEvent(projectile, hit.entity());
            manager.callEvent(event);
            cancelled = event.isCancelled();
        }
        if (hits) {
            ProjectileHitEvent event =
                    new ProjectileHitEvent(projectile, hit.entity(), hit.block(), hit.face());
            event.setCancelled(cancelled);
            manager.callEvent(event);
            cancelled = event.isCancelled();
        }
        if (cancelled) {
            hook.cancelled(true);
        }
    }

    /**
     * The projectile is not in the world yet (see {@link PendingSpawns}). As Paper, a cancelled
     * shot removes what the event names as the projectile, and another entity named there takes the
     * game's place.
     */
    void onShootBow(EntityShootBow hook) {
        if (!manager.hasListeners(EntityShootBowEvent.class)
                || !(server.objects().entity(hook.shooter()) instanceof LivingEntity shooter)) {
            return;
        }
        PendingSpawns pending = server.objects().pendingSpawns();
        pending.begin(hook.projectile());
        boolean added = false;
        try {
            Entity projectile = server.objects().entity(hook.projectile());
            EntityShootBowEvent event =
                    new EntityShootBowEvent(
                            shooter,
                            server.objects().mirror(hook.bow()),
                            server.items().stack(hook.consumable()),
                            projectile,
                            hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND,
                            hook.force(),
                            true);
            manager.callEvent(event);
            Entity chosen = event.getProjectile();
            boolean replaced = chosen != projectile;
            if (event.isCancelled()) {
                hook.cancelled(true);
                if (replaced && chosen != null) {
                    chosen.remove();
                }
            } else if (replaced) {
                hook.projectileReplaced(true);
            }
            added = !event.isCancelled() && !replaced;
            if (!added && projectile instanceof ErisEntity own) {
                own.notAdded();
            }
        } finally {
            pending.finish(hook.projectile(), added);
        }
    }

    void onPotionSplash(PotionSplash hook) {
        if (!manager.hasListeners(PotionSplashEvent.class)) {
            return;
        }
        ThrownPotion potion = server.objects().thrownPotion(hook.potion());
        Map<LivingEntity, Double> affected = new HashMap<>();
        Map<LivingEntity, LivingEntityBridge> bridges = new HashMap<>();
        for (PotionSplash.Affected each : hook.affected()) {
            if (server.objects().entity(each.entity()) instanceof LivingEntity living) {
                affected.put(living, each.intensity());
                bridges.put(living, each.entity());
            }
        }
        Map<LivingEntity, Double> before = Map.copyOf(affected);
        Hit hit = hit(hook.impact());
        PotionSplashEvent event =
                new PotionSplashEvent(potion, hit.entity(), hit.block(), hit.face(), affected);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        Map<LivingEntity, Double> after = new HashMap<>();
        for (LivingEntity living : event.getAffectedEntities()) {
            after.put(living, event.getIntensity(living));
        }
        if (after.equals(before)) {
            return; // the game's own code applies the splash
        }
        List<PotionSplash.Affected> edited = new ArrayList<>(after.size());
        after.forEach((living, intensity) -> {
            LivingEntityBridge bridge = bridges.get(living);
            if (bridge == null) {
                bridge = bridgeOf(living);
            }
            if (bridge != null) {
                double share = Math.max(0, Math.min(1, intensity));
                edited.add(new PotionSplash.Affected(bridge, share));
            }
        });
        hook.affected(edited);
    }

    void onTargetHit(TargetHit hook) {
        if (!manager.hasListeners(TargetHitEvent.class)
                || !(server.objects().entity(hook.projectile()) instanceof Projectile projectile)) {
            return;
        }
        Hit hit = hit(hook.impact());
        if (hit.block() == null) {
            return;
        }
        TargetHitEvent event =
                new TargetHitEvent(projectile, hit.block(), hit.face(), hook.strength());
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        hook.strength(event.getSignalStrength());
    }

    /** As Paper, which reads the experience and the effect and ignores a cancel. */
    void onExpBottle(ExpBottle hook) {
        if (!manager.hasListeners(ExpBottleEvent.class)
                || !(server.objects().entity(hook.projectile())
                        instanceof ThrownExpBottle bottle)) {
            return;
        }
        Hit hit = hit(hook.impact());
        ExpBottleEvent event =
                new ExpBottleEvent(bottle, hit.entity(), hit.block(), hit.face(), hook.amount());
        event.setShowEffect(hook.effect());
        manager.callEvent(event);
        hook.amount(event.getExperience());
        hook.effect(event.getShowEffect());
    }

    void onWaterSplash(WaterSplash hook) {
        if (!manager.hasListeners(PotionSplashEvent.class)) {
            return;
        }
        ThrownPotion potion = server.objects().thrownPotion(hook.potion());
        Map<LivingEntity, LivingEntityBridge> bridges = new HashMap<>();
        Map<LivingEntity, Double> affected = new HashMap<>();
        for (PotionSplash.Affected each : hook.affected()) {
            if (server.objects().entity(each.entity()) instanceof LivingEntity living) {
                affected.put(living, each.intensity());
                bridges.put(living, each.entity());
            }
        }
        Set<LivingEntity> rehydrate = living(hook.rehydrate(), bridges);
        Set<LivingEntity> extinguish = living(hook.extinguish(), bridges);
        Set<LivingEntity> damage = new HashSet<>(affected.keySet());
        Set<LivingEntity> wet = Set.copyOf(rehydrate);
        Set<LivingEntity> out = Set.copyOf(extinguish);
        Hit hit = hit(hook.impact());
        WaterBottleSplashEvent event =
                new WaterBottleSplashEvent(
                        potion,
                        hit.entity(),
                        hit.block(),
                        hit.face(),
                        affected,
                        rehydrate,
                        extinguish);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        // Only a change is written: the game's own code applies an unedited splash.
        if (!damage.equals(new HashSet<>(event.getToDamage()))) {
            hook.damage(bridgesOf(event.getToDamage(), bridges));
        }
        if (!wet.equals(new HashSet<>(event.getToRehydrate()))) {
            hook.rehydrate(bridgesOf(event.getToRehydrate(), bridges));
        }
        if (!out.equals(new HashSet<>(event.getToExtinguish()))) {
            hook.extinguish(bridgesOf(event.getToExtinguish(), bridges));
        }
    }

    private Set<LivingEntity> living(
            List<LivingEntityBridge> from, Map<LivingEntity, LivingEntityBridge> bridges) {
        Set<LivingEntity> found = new HashSet<>();
        for (LivingEntityBridge each : from) {
            if (server.objects().entity(each) instanceof LivingEntity living) {
                found.add(living);
                bridges.put(living, each);
            }
        }
        return found;
    }

    private List<LivingEntityBridge> bridgesOf(
            Iterable<LivingEntity> living, Map<LivingEntity, LivingEntityBridge> known) {
        List<LivingEntityBridge> found = new ArrayList<>();
        for (LivingEntity each : living) {
            LivingEntityBridge bridge = known.get(each);
            if (bridge == null) {
                bridge = bridgeOf(each);
            }
            if (bridge != null) {
                found.add(bridge);
            }
        }
        return found;
    }

    /** An entity a plugin added to the list: found in the worlds, or null. */
    private LivingEntityBridge bridgeOf(LivingEntity living) {
        if (living instanceof Player player) {
            return server.objects().bridgeOf(player);
        }
        for (WorldBridge world : server.bridge().worlds().list()) {
            Optional<EntityBridge> found = world.entity(living.getUniqueId());
            if (found.isPresent()) {
                return found.get() instanceof LivingEntityBridge bridge ? bridge : null;
            }
        }
        return null;
    }

    /** The cloud is not in the world yet; it counts as not added when refused or left empty. */
    void onLingeringSplash(LingeringSplash hook) {
        if (!manager.hasListeners(LingeringPotionSplashEvent.class)) {
            return;
        }
        PendingSpawns pending = server.objects().pendingSpawns();
        pending.begin(hook.cloud());
        boolean added = false;
        try {
            ThrownPotion potion = server.objects().thrownPotion(hook.potion());
            AreaEffectCloud cloud = server.objects().areaEffectCloud(hook.cloud());
            Hit hit = hit(hook.impact());
            LingeringPotionSplashEvent event =
                    new LingeringPotionSplashEvent(
                            potion, hit.entity(), hit.block(), hit.face(), cloud);
            event.allowsEmptyCreation(hook.allowEmptyCloud());
            manager.callEvent(event);
            hook.allowEmptyCloud(event.allowsEmptyCreation());
            if (event.isCancelled()) {
                hook.cancelled(true);
            }
            added =
                    !event.isCancelled()
                            && (event.allowsEmptyCreation() || hasEffects(hook.cloud()));
            if (!added && cloud instanceof ErisEntity own) {
                own.notAdded();
            }
        } finally {
            pending.finish(hook.cloud(), added);
        }
    }

    private boolean hasEffects(EntityBridge cloud) {
        CloudPotion potion =
                cloud.areaEffectCloud()
                        .map(AreaEffectCloudBridge::potion)
                        .orElse(CloudPotion.EMPTY);
        return !potion.customEffects().isEmpty()
                || potion.potionKey()
                        .flatMap(server.bridge().items()::potionEffects)
                        .filter(effects -> !effects.isEmpty())
                        .isPresent();
    }
}
