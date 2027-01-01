// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityShootBow;
import dev.brms.eris.bridge.ExpBottle;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LingeringSplash;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PotionSplash;
import dev.brms.eris.bridge.ProjectileHit;
import dev.brms.eris.bridge.ProjectileHooks;
import dev.brms.eris.bridge.ProjectileImpact;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.TargetHit;
import dev.brms.eris.bridge.WaterSplash;
import dev.brms.eris.mc1211.platform.PiercingIgnore;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.ProjectileMixinSupport;
import dev.brms.eris.mc1211.platform.ProjectileNote;
import dev.brms.eris.mc1211.platform.TargetBlockSupport;
import dev.brms.eris.mc1211.platform.mixin.AreaEffectCloudAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.axolotl.Axolotl;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The projectile hooks of ADR-065. A switch of {@link ProjectileMixinSupport} is on only while a
 * plugin listens to its hook.
 */
final class ErisProjectileHooks
        implements ProjectileHooks,
                ProjectileMixinSupport.Hit,
                ProjectileMixinSupport.Bow,
                ProjectileMixinSupport.Splash,
                ProjectileMixinSupport.Lingering,
                ProjectileMixinSupport.ExpBottles,
                ProjectileMixinSupport.WaterSplashes,
                TargetBlockSupport.Handler {

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final System.Logger logger;
    private final SimpleHookPoint<ProjectileHit> hit;
    private final SimpleHookPoint<EntityShootBow> shootBow;
    private final ActivatingHookPoint<ProjectileHit> hitActive;
    private final ActivatingHookPoint<EntityShootBow> shootBowActive;
    private final SimpleHookPoint<PotionSplash> splash;
    private final SimpleHookPoint<LingeringSplash> lingering;
    private final ActivatingHookPoint<PotionSplash> splashActive;
    private final ActivatingHookPoint<LingeringSplash> lingeringActive;
    private final SimpleHookPoint<TargetHit> targetHit;
    private final SimpleHookPoint<ExpBottle> expBottle;
    private final SimpleHookPoint<WaterSplash> waterSplash;
    private final ActivatingHookPoint<TargetHit> targetHitActive;
    private final ActivatingHookPoint<ExpBottle> expBottleActive;
    private final ActivatingHookPoint<WaterSplash> waterSplashActive;
    private final Set<String> failed = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisProjectileHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.logger = logger;
        this.hit = new SimpleHookPoint<>("entity.projectileHit", logger);
        this.shootBow = new SimpleHookPoint<>("entity.shootBow", logger);
        this.hitActive = new ActivatingHookPoint<>(hit, this::sync);
        this.shootBowActive = new ActivatingHookPoint<>(shootBow, this::sync);
        this.splash = new SimpleHookPoint<>("entity.potionSplash", logger);
        this.lingering = new SimpleHookPoint<>("entity.lingeringSplash", logger);
        this.splashActive = new ActivatingHookPoint<>(splash, this::sync);
        this.lingeringActive = new ActivatingHookPoint<>(lingering, this::sync);
        this.targetHit = new SimpleHookPoint<>("entity.targetHit", logger);
        this.expBottle = new SimpleHookPoint<>("entity.expBottle", logger);
        this.waterSplash = new SimpleHookPoint<>("entity.waterSplash", logger);
        this.targetHitActive = new ActivatingHookPoint<>(targetHit, this::sync);
        this.expBottleActive = new ActivatingHookPoint<>(expBottle, this::sync);
        this.waterSplashActive = new ActivatingHookPoint<>(waterSplash, this::sync);
    }

    @Override
    public HookPoint<TargetHit> targetHit() {
        return targetHitActive;
    }

    @Override
    public HookPoint<ExpBottle> expBottle() {
        return expBottleActive;
    }

    @Override
    public HookPoint<WaterSplash> waterSplash() {
        return waterSplashActive;
    }

    @Override
    public HookPoint<ProjectileHit> hit() {
        return hitActive;
    }

    @Override
    public HookPoint<EntityShootBow> shootBow() {
        return shootBowActive;
    }

    @Override
    public HookPoint<PotionSplash> potionSplash() {
        return splashActive;
    }

    @Override
    public HookPoint<LingeringSplash> lingeringSplash() {
        return lingeringActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        ProjectileMixinSupport.set(
                hit.hasSubscribers() ? this : null,
                shootBow.hasSubscribers() ? this : null,
                splash.hasSubscribers() ? this : null,
                lingering.hasSubscribers() ? this : null);
        ProjectileMixinSupport.setBottles(
                expBottle.hasSubscribers() ? this : null,
                waterSplash.hasSubscribers() ? this : null);
        TargetBlockSupport.set(targetHit.hasSubscribers() ? this : null);
        // A refused shot gets its ammunition back through the same record as a refused launch.
        PluginSpawnRefusal.armedForShots(shootBow.hasSubscribers());
    }

    synchronized void close() {
        closed = true;
        ProjectileMixinSupport.clear(this);
        TargetBlockSupport.clear(this);
        PluginSpawnRefusal.armedForShots(false);
    }

    @Override
    public boolean impact(Projectile projectile, HitResult ray, boolean byMod) {
        try {
            if (!server.isSameThread()) {
                return byMod;
            }
            ProjectileNote note = (ProjectileNote) projectile;
            note.eris$blockRefused(false);
            if (byMod || ray.getType() == HitResult.Type.MISS || PromotionGuard.active()) {
                return byMod;
            }
            ProjectileImpact impact = impactOf(projectile, ray);
            if (impact == null) {
                return false;
            }
            ProjectileHit payload = new ProjectileHit(bridge.entity(projectile), impact);
            hit.fire(payload);
            if (!payload.cancelled()) {
                return false;
            }
            if (ray instanceof EntityHitResult struck) {
                // Without this a piercing arrow would hit the same entity again at once.
                if (projectile instanceof AbstractArrow arrow && arrow.getPierceLevel() > 0) {
                    ((PiercingIgnore) arrow).eris$ignore(struck.getEntity());
                }
                return true;
            }
            // Never true for a block: the projectile would fly through the wall.
            note.eris$blockRefused(true);
            return false;
        } catch (Throwable t) {
            failed("projectile hit", t);
            return byMod;
        }
    }

    private ProjectileImpact impactOf(Projectile projectile, HitResult ray) {
        if (ray instanceof EntityHitResult struck) {
            return ProjectileImpact.onEntity(bridge.entity(struck.getEntity()));
        }
        if (ray instanceof BlockHitResult block) {
            BlockPos at = block.getBlockPos();
            return ProjectileImpact.onBlock(
                    new BlockRef(
                            projectile.level().dimension().location().toString(),
                            new BlockCoord(at.getX(), at.getY(), at.getZ())),
                    side(block.getDirection()));
        }
        return null;
    }

    static BlockSide side(Direction direction) {
        return switch (direction) {
            case DOWN -> BlockSide.DOWN;
            case UP -> BlockSide.UP;
            case NORTH -> BlockSide.NORTH;
            case SOUTH -> BlockSide.SOUTH;
            case WEST -> BlockSide.WEST;
            case EAST -> BlockSide.EAST;
        };
    }

    @Override
    public ProjectileMixinSupport.Shot shoot(
            LivingEntity shooter,
            ItemStack weapon,
            ItemStack ammo,
            Projectile projectile,
            InteractionHand hand,
            float force) {
        McEntity arrow = null;
        try {
            // ADR-016: a fake player never fires.
            if (shooter instanceof FakePlayer
                    || weapon.isEmpty()
                    || !server.isSameThread()
                    || PromotionGuard.active()) {
                return ProjectileMixinSupport.Shot.GO;
            }
            EntityBridge made = bridge.entity(projectile);
            arrow = (McEntity) made;
            // In no world yet: the wrapper must keep it for as long as plugins see it.
            arrow.hold(projectile);
            EntityShootBow payload =
                    new EntityShootBow(
                            bridge.living(shooter),
                            liveStack(shooter, weapon),
                            bridge.itemCodec().snapshot(ammo),
                            made,
                            hand == InteractionHand.OFF_HAND,
                            force);
            shootBow.fire(payload);
            if (payload.cancelled()) {
                return ProjectileMixinSupport.Shot.REFUSED;
            }
            return payload.projectileReplaced()
                    ? ProjectileMixinSupport.Shot.REPLACED
                    : ProjectileMixinSupport.Shot.GO;
        } catch (Throwable t) {
            failed("shot", t);
            return ProjectileMixinSupport.Shot.GO;
        } finally {
            if (arrow != null) {
                arrow.release();
            }
        }
    }

    /**
     * A view of the weapon's own stack. In a player's inventory it keeps its slot; anywhere else (a
     * mob's hand) the view writes to the object itself.
     */
    private LiveStack liveStack(LivingEntity shooter, ItemStack weapon) {
        if (shooter instanceof ServerPlayer player) {
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                if (player.getInventory().getItem(slot) == weapon) {
                    McInventory home = (McInventory) bridge.wrap(player).inventory();
                    return McLiveStack.inPlace(bridge, home, slot, weapon, weapon.getItem());
                }
            }
        }
        McInventory held = McInventory.ofContainer(bridge, new SimpleContainer(weapon), null);
        return McLiveStack.inPlace(bridge, held, 0, weapon, weapon.getItem());
    }

    @Override
    public ProjectileMixinSupport.Splashed splash(ThrownPotion potion, HitResult ray) {
        try {
            if (!server.isSameThread() || PromotionGuard.active()) {
                return ProjectileMixinSupport.Splashed.UNTOUCHED;
            }
            ProjectileImpact impact = impactOf(potion, ray);
            if (impact == null) {
                return ProjectileMixinSupport.Splashed.UNTOUCHED;
            }
            // The game's own rule of who gets how much.
            Entity direct = ray instanceof EntityHitResult struck ? struck.getEntity() : null;
            Map<LivingEntity, Double> fakes = new LinkedHashMap<>();
            List<PotionSplash.Affected> affected = new ArrayList<>();
            AABB reach = potion.getBoundingBox().inflate(4.0, 2.0, 4.0);
            for (LivingEntity living :
                    potion.level().getEntitiesOfClass(LivingEntity.class, reach)) {
                double squared = potion.distanceToSqr(living);
                if (!living.isAffectedByPotions() || squared >= 16.0) {
                    continue;
                }
                double intensity = living == direct ? 1.0 : 1.0 - Math.sqrt(squared) / 4.0;
                // ADR-016: plugins do not see a fake player, which keeps what the game gives it.
                if (living instanceof FakePlayer) {
                    fakes.put(living, intensity);
                } else {
                    affected.add(new PotionSplash.Affected(bridge.living(living), intensity));
                }
            }
            PotionSplash payload = new PotionSplash(bridge.entity(potion), impact, affected);
            splash.fire(payload);
            if (payload.cancelled()) {
                return new ProjectileMixinSupport.Splashed(true, null);
            }
            if (!payload.edited()) {
                return ProjectileMixinSupport.Splashed.UNTOUCHED;
            }
            Map<LivingEntity, Double> wanted = new LinkedHashMap<>();
            for (PotionSplash.Affected one : payload.affected()) {
                if (((McEntity) one.entity()).live() instanceof LivingEntity living) {
                    wanted.put(living, one.intensity());
                }
            }
            wanted.putAll(fakes);
            return new ProjectileMixinSupport.Splashed(false, wanted);
        } catch (Throwable t) {
            failed("potion splash", t);
            return ProjectileMixinSupport.Splashed.UNTOUCHED;
        }
    }

    @Override
    public ProjectileMixinSupport.Cloud cloud(
            ThrownPotion potion, HitResult ray, AreaEffectCloud cloud, boolean hadEffects) {
        // What the game does without a listener: a cloud only for a potion with effects.
        ProjectileMixinSupport.Cloud unasked =
                hadEffects ? ProjectileMixinSupport.Cloud.ADD : ProjectileMixinSupport.Cloud.EMPTY;
        McEntity wrapper = null;
        try {
            ProjectileImpact impact = impactOf(potion, ray);
            if (!server.isSameThread() || impact == null || PromotionGuard.active()) {
                return unasked;
            }
            EntityBridge made = bridge.entity(cloud);
            wrapper = (McEntity) made;
            wrapper.hold(cloud);
            LingeringSplash payload = new LingeringSplash(bridge.entity(potion), impact, made);
            lingering.fire(payload);
            if (payload.cancelled()) {
                return ProjectileMixinSupport.Cloud.CANCELLED;
            }
            boolean empty = !((AreaEffectCloudAccess) cloud).eris$potionContents().hasEffects();
            return cloud.isRemoved() || empty && !payload.allowEmptyCloud()
                    ? ProjectileMixinSupport.Cloud.EMPTY
                    : ProjectileMixinSupport.Cloud.ADD;
        } catch (Throwable t) {
            failed("lingering splash", t);
            return unasked;
        } finally {
            if (wrapper != null) {
                wrapper.release();
            }
        }
    }

    @Override
    public TargetBlockSupport.Verdict hit(
            Level level, BlockHitResult ray, Entity projectile, int strength) {
        try {
            if (!targetHit.hasSubscribers() || PromotionGuard.active()) {
                return new TargetBlockSupport.Verdict(false, strength);
            }
            BlockPos at = ray.getBlockPos();
            TargetHit payload =
                    new TargetHit(
                            bridge.entity(projectile),
                            ProjectileImpact.onBlock(
                                    new BlockRef(
                                            level.dimension().location().toString(),
                                            new BlockCoord(at.getX(), at.getY(), at.getZ())),
                                    side(ray.getDirection())),
                            strength);
            targetHit.fire(payload);
            return new TargetBlockSupport.Verdict(
                    payload.cancelled(), payload.cancelled() ? strength : payload.strength());
        } catch (Throwable t) {
            failed("target hit", t);
            return new TargetBlockSupport.Verdict(false, strength);
        }
    }

    @Override
    public ProjectileMixinSupport.Bottle broke(
            ThrownExperienceBottle bottle, HitResult ray, int amount) {
        ProjectileMixinSupport.Bottle unasked =
                new ProjectileMixinSupport.Bottle(false, amount, true);
        try {
            ProjectileImpact impact = impactOf(bottle, ray);
            if (!server.isSameThread() || impact == null || PromotionGuard.active()) {
                return unasked;
            }
            ExpBottle payload = new ExpBottle(bridge.entity(bottle), impact, amount, true);
            expBottle.fire(payload);
            return new ProjectileMixinSupport.Bottle(
                    payload.cancelled(), payload.amount(), payload.effect());
        } catch (Throwable t) {
            failed("experience bottle", t);
            return unasked;
        }
    }

    @Override
    public ProjectileMixinSupport.Watered water(ThrownPotion potion, HitResult ray) {
        try {
            ProjectileImpact impact = impactOf(potion, ray);
            if (!server.isSameThread() || impact == null || PromotionGuard.active()) {
                return ProjectileMixinSupport.Watered.UNTOUCHED;
            }
            // What ThrownPotion#applyWater is about to do, without doing it.
            AABB reach = potion.getBoundingBox().inflate(4.0, 2.0, 4.0);
            Set<LivingEntity> damage = new LinkedHashSet<>();
            Set<LivingEntity> extinguish = new LinkedHashSet<>();
            Set<LivingEntity> rehydrate = new LinkedHashSet<>();
            for (LivingEntity living :
                    potion.level().getEntitiesOfClass(LivingEntity.class, reach)) {
                if (living instanceof Axolotl) {
                    rehydrate.add(living);
                }
                if (potion.distanceToSqr(living) < 16.0) {
                    if (living.isSensitiveToWater()) {
                        damage.add(living);
                    }
                    if (living.isOnFire() && living.isAlive()) {
                        extinguish.add(living);
                    }
                }
            }
            List<PotionSplash.Affected> affected = new ArrayList<>();
            for (LivingEntity living : damage) {
                if (!(living instanceof FakePlayer)) {
                    affected.add(new PotionSplash.Affected(bridge.living(living), 1.0));
                }
            }
            WaterSplash payload =
                    new WaterSplash(
                            bridge.entity(potion),
                            impact,
                            affected,
                            seen(damage),
                            seen(rehydrate),
                            seen(extinguish));
            waterSplash.fire(payload);
            if (payload.cancelled()) {
                return new ProjectileMixinSupport.Watered(true, null);
            }
            Set<LivingEntity> hurt = wanted(payload.damage(), damage);
            Set<LivingEntity> wet = wanted(payload.rehydrate(), rehydrate);
            Set<LivingEntity> out = wanted(payload.extinguish(), extinguish);
            if (hurt.equals(damage) && wet.equals(rehydrate) && out.equals(extinguish)) {
                return ProjectileMixinSupport.Watered.UNTOUCHED;
            }
            return new ProjectileMixinSupport.Watered(
                    false, new ProjectileMixinSupport.Water(hurt, wet, out));
        } catch (Throwable t) {
            failed("water splash", t);
            return ProjectileMixinSupport.Watered.UNTOUCHED;
        }
    }

    // ADR-016: plugins do not see a fake player, which keeps what the game gives it.
    private List<LivingEntityBridge> seen(Set<LivingEntity> living) {
        List<LivingEntityBridge> seen = new ArrayList<>();
        for (LivingEntity one : living) {
            if (!(one instanceof FakePlayer)) {
                seen.add(bridge.living(one));
            }
        }
        return seen;
    }

    private static Set<LivingEntity> wanted(
            List<LivingEntityBridge> named, Set<LivingEntity> game) {
        Set<LivingEntity> wanted = new LinkedHashSet<>();
        for (LivingEntityBridge one : named) {
            if (((McEntity) one).live() instanceof LivingEntity living) {
                wanted.add(living);
            }
        }
        for (LivingEntity living : game) {
            if (living instanceof FakePlayer) {
                wanted.add(living);
            }
        }
        return wanted;
    }

    private void failed(String what, Throwable t) {
        if (failed.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }
}
