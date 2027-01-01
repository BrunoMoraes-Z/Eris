// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.CreeperPower;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityCombust;
import dev.brms.eris.bridge.EntityConversion;
import dev.brms.eris.bridge.EntityStateHooks;
import dev.brms.eris.bridge.EntityTame;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport.Fire;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport.Ignition;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.ZombieVillager;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The entity state hooks of ADR-050, decided by Mixins that all mods pass through. Server thread; a
 * fake player never fires; every failure is logged once and lets the game go on. The mob target
 * hook of ADR-052 is decided by {@link ErisTargetHook}.
 */
final class ErisEntityStateHooks
        implements EntityStateHooks,
                EntityStateMixinSupport.Combust,
                EntityStateMixinSupport.Tame,
                EntityStateMixinSupport.Conversion,
                EntityStateMixinSupport.Power {

    /**
     * Classes of test pack mods that use the result of {@code convertTo} without a null check, so a
     * refusal would stop the server: a conversion they ask for fires nothing (ADR-050, as built).
     */
    private static final Set<String> CANNOT_TAKE_REFUSAL =
            Set.of(
                    "twilightforest.entity.monster.RisingZombie",
                    // Transformation powder and ominous fire.
                    "twilightforest.util.entities.EntityUtil");

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<EntityCombust> combust;
    private final SimpleHookPoint<EntityTame> tame;
    private final SimpleHookPoint<EntityConversion> convert;
    private final SimpleHookPoint<CreeperPower> creeperPower;
    private final ActivatingHookPoint<EntityCombust> combustActive;
    private final ActivatingHookPoint<EntityTame> tameActive;
    private final ActivatingHookPoint<EntityConversion> convertActive;
    private final ActivatingHookPoint<CreeperPower> creeperPowerActive;
    private final SimpleHookPoint<EntityTarget> target;
    private final ActivatingHookPoint<EntityTarget> targetActive;
    private final ErisTargetHook targetHook;
    // Guarded by this.
    private boolean closed;
    private boolean failed;

    ErisEntityStateHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.combust = new SimpleHookPoint<>("entity.combust", logger);
        this.tame = new SimpleHookPoint<>("entity.tame", logger);
        this.convert = new SimpleHookPoint<>("entity.convert", logger);
        this.creeperPower = new SimpleHookPoint<>("entity.creeperPower", logger);
        this.combustActive = new ActivatingHookPoint<>(combust, this::sync);
        this.tameActive = new ActivatingHookPoint<>(tame, this::sync);
        this.convertActive = new ActivatingHookPoint<>(convert, this::sync);
        this.creeperPowerActive = new ActivatingHookPoint<>(creeperPower, this::sync);
        this.target = new SimpleHookPoint<>("entity.target", logger);
        this.targetActive = new ActivatingHookPoint<>(target, this::sync);
        this.targetHook = new ErisTargetHook(bridge, logger, target);
    }

    @Override
    public HookPoint<EntityCombust> combust() {
        return combustActive;
    }

    @Override
    public HookPoint<EntityTame> tame() {
        return tameActive;
    }

    @Override
    public HookPoint<EntityConversion> convert() {
        return convertActive;
    }

    @Override
    public HookPoint<CreeperPower> creeperPower() {
        return creeperPowerActive;
    }

    @Override
    public HookPoint<EntityTarget> target() {
        return targetActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        EntityStateMixinSupport.set(
                combust.hasSubscribers() ? this : null,
                tame.hasSubscribers() ? this : null,
                convert.hasSubscribers() ? this : null,
                creeperPower.hasSubscribers() ? this : null);
        TargetMixinSupport.set(target.hasSubscribers() ? targetHook : null);
    }

    synchronized void close() {
        closed = true;
        EntityStateMixinSupport.set(null, null, null, null);
        EntityStateMixinSupport.clearNotes();
        TargetMixinSupport.set(null);
        TargetMixinSupport.clearNotes();
    }

    private static boolean onServerThread(Entity entity) {
        return entity.level() instanceof ServerLevel level && level.getServer().isSameThread();
    }

    /** Whether {@code actor} is a fake player or a projectile of one (ADR-016). */
    private static boolean fake(Entity actor) {
        return actor instanceof FakePlayer
                || actor instanceof Projectile projectile
                        && projectile.getOwner() instanceof FakePlayer;
    }

    private void failed(String what, Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }

    // --- combust ----------------------------------------------------------------------------

    @Override
    public boolean allows(Entity entity, float seconds) {
        try {
            if (!onServerThread(entity)) {
                return true;
            }
            // Taken before any other exit: a note never outlives its decision.
            Ignition noted = EntityStateMixinSupport.takeIgnition(entity);
            if (!combust.hasSubscribers()
                    || entity instanceof FakePlayer
                    || noted != null
                            && (noted.fire() == Fire.SILENT
                                    || noted.combuster() != null && fake(noted.combuster()))) {
                return true;
            }
            EntityCombust payload = combustOf(entity, noted, seconds);
            PromotionGuard.fire(combust, payload);
            if (payload.cancelled() || entity.isRemoved()) {
                // These two sites raise the counter to 0 before they ignite: without this the next
                // tick raises it to 1 and the entity burns in spite of the refusal (as Paper).
                if (noted != null
                        && (noted.fire() == Fire.FIRE_BLOCK || noted.fire() == Fire.LIGHTNING)) {
                    entity.setRemainingFireTicks(entity.getRemainingFireTicks() - 1);
                }
                return false;
            }
            if (payload.seconds() != seconds) {
                entity.igniteForTicks(Mth.floor(payload.seconds() * 20.0F));
                return false;
            }
            return true;
        } catch (Throwable t) {
            failed("combust", t);
            return true;
        }
    }

    private EntityCombust combustOf(Entity entity, Ignition noted, float seconds) {
        EntityBridge victim = bridge.entity(entity);
        if (noted == null) {
            return EntityCombust.plain(victim, seconds);
        }
        if (noted.combuster() != null) {
            return EntityCombust.byEntity(victim, bridge.entity(noted.combuster()), seconds);
        }
        BlockPos at = noted.block();
        // Lava: the block at the entity's feet, when that is lava.
        if (at == null && entity.level().getFluidState(entity.blockPosition()).is(FluidTags.LAVA)) {
            at = entity.blockPosition();
        }
        Optional<BlockRef> block =
                at == null
                        ? Optional.empty()
                        : Optional.of(
                                new BlockRef(
                                        entity.level().dimension().location().toString(),
                                        new BlockCoord(at.getX(), at.getY(), at.getZ())));
        return EntityCombust.byBlock(victim, block, seconds);
    }

    // --- tame -------------------------------------------------------------------------------

    @Override
    public boolean refuses(Animal animal, Player tamer) {
        try {
            if (!tame.hasSubscribers()
                    || PromotionGuard.active()
                    || !(tamer instanceof ServerPlayer player)
                    || player instanceof FakePlayer
                    || !onServerThread(animal)) {
                return false;
            }
            EntityTame payload = new EntityTame(bridge.entity(animal), bridge.wrap(player));
            tame.fire(payload);
            return payload.cancelled() || animal.isRemoved();
        } catch (Throwable t) {
            failed("tame", t);
            return false;
        }
    }

    // --- conversion -------------------------------------------------------------------------

    @Override
    public boolean allows(Mob original, Mob replacement) {
        try {
            if (!onServerThread(original)) {
                return true;
            }
            Consumer<Integer> timer = EntityStateMixinSupport.takeTimer(original);
            if (!convert.hasSubscribers() || calledBy(CANNOT_TAKE_REFUSAL)) {
                return true;
            }
            // Plugins get a usable entity: the game repeats these copies after the call.
            replacement.copyPosition(original);
            replacement.setBaby(original.isBaby());
            replacement.setNoAi(original.isNoAi());
            if (original.hasCustomName()) {
                replacement.setCustomName(original.getCustomName());
                replacement.setCustomNameVisible(original.isCustomNameVisible());
            }
            if (original.isPersistenceRequired()) {
                replacement.setPersistenceRequired();
            }
            replacement.setInvulnerable(original.isInvulnerable());
            EntityConversion payload =
                    new EntityConversion(
                            bridge.entity(original),
                            bridge.entity(replacement),
                            reasonOf(original, replacement),
                            Optional.empty());
            PromotionGuard.fire(convert, payload);
            if (!payload.cancelled() && !original.isRemoved()) {
                return true;
            }
            reset(original, timer);
            return false;
        } catch (Throwable t) {
            failed("conversion", t);
            return true;
        }
    }

    /**
     * Whether one of {@code classes} is among the nearest callers. Walks the stack, so only for a
     * rare path with a subscriber.
     */
    static boolean calledBy(Set<String> classes) {
        return StackWalker.getInstance()
                .walk(frames ->
                        frames.limit(32).anyMatch(frame -> classes.contains(frame.getClassName())));
    }

    /** After a refusal, or the game asks again every tick. Unknown mod mobs are left alone. */
    private static void reset(Mob original, Consumer<Integer> timer) {
        if (timer == null) {
            return;
        }
        if (original instanceof AbstractPiglin || original instanceof Hoglin) {
            timer.accept(0);
        } else if (original instanceof Zombie || original instanceof Skeleton) {
            timer.accept(300);
        }
    }

    private static EntityConversion.Reason reasonOf(Mob original, Mob replacement) {
        EntityType<?> to = replacement.getType();
        if (original instanceof Villager && to == EntityType.ZOMBIE_VILLAGER) {
            return EntityConversion.Reason.INFECTION;
        }
        if (original instanceof ZombieVillager && to == EntityType.VILLAGER) {
            return EntityConversion.Reason.CURED;
        }
        if (original instanceof Zombie && (to == EntityType.DROWNED || to == EntityType.ZOMBIE)) {
            return EntityConversion.Reason.DROWNED;
        }
        if (original instanceof Skeleton && to == EntityType.STRAY) {
            return EntityConversion.Reason.FROZEN;
        }
        if (original instanceof AbstractPiglin && to == EntityType.ZOMBIFIED_PIGLIN) {
            return EntityConversion.Reason.PIGLIN_ZOMBIFIED;
        }
        return EntityConversion.Reason.UNKNOWN;
    }

    @Override
    public boolean allowsZap(LivingEntity original, LivingEntity replacement, LightningBolt bolt) {
        try {
            if (!onServerThread(original)) {
                return true;
            }
            EntityStateMixinSupport.takeTimer(original);
            if (!convert.hasSubscribers() || bolt.getCause() instanceof FakePlayer) {
                return true;
            }
            EntityConversion payload =
                    new EntityConversion(
                            bridge.entity(original),
                            bridge.entity(replacement),
                            EntityConversion.Reason.LIGHTNING,
                            Optional.of(bridge.entity(bolt)));
            PromotionGuard.fire(convert, payload);
            return !payload.cancelled() && !original.isRemoved();
        } catch (Throwable t) {
            failed("zap", t);
            return true;
        }
    }

    // --- creeper ----------------------------------------------------------------------------

    @Override
    public boolean allows(Creeper creeper, LightningBolt bolt) {
        try {
            if (!creeperPower.hasSubscribers()
                    || !onServerThread(creeper)
                    || bolt.getCause() instanceof FakePlayer) {
                return true;
            }
            CreeperPower payload = new CreeperPower(bridge.entity(creeper), bridge.entity(bolt));
            PromotionGuard.fire(creeperPower, payload);
            return !payload.cancelled();
        } catch (Throwable t) {
            failed("creeper power", t);
            return true;
        }
    }
}
