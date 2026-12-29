// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of mob behaviour (ADR-071), reached through {@link EntityHooks#mobs()}. All fire on
 * the server thread. Each is subscribed only while a plugin listens to a matching Bukkit event.
 */
public interface MobHooks {

    /** Gliding starts or stops. */
    @AnyThread
    default HookPoint<EntityToggle> glide() {
        return HookPoint.none();
    }

    /** Swimming starts or stops. */
    @AnyThread
    default HookPoint<EntityToggle> swim() {
        return HookPoint.none();
    }

    /** A pose changes. */
    @AnyThread
    default HookPoint<PoseChange> pose() {
        return HookPoint.none();
    }

    /** A horse jumps. */
    @AnyThread
    default HookPoint<HorseJump> horseJump() {
        return HookPoint.none();
    }

    /** A creeper is lit. */
    @AnyThread
    default HookPoint<CreeperIgnite> ignite() {
        return HookPoint.none();
    }

    /** Anger changes. */
    @AnyThread
    default HookPoint<MobAnger> anger() {
        return HookPoint.none();
    }

    /** An enderman is looked at. */
    @AnyThread
    default HookPoint<EndermanStare> stare() {
        return HookPoint.none();
    }

    /** An enderman escapes. */
    @AnyThread
    default HookPoint<EndermanEscape> escape() {
        return HookPoint.none();
    }

    /** A trap springs. */
    @AnyThread
    default HookPoint<HorseTrap> horseTrap() {
        return HookPoint.none();
    }

    /** A spell is cast. */
    @AnyThread
    default HookPoint<SpellCast> spell() {
        return HookPoint.none();
    }

    /** A mob state flips. */
    @AnyThread
    default HookPoint<MobFlag> flag() {
        return HookPoint.none();
    }

    /** A pufferfish puffs. */
    @AnyThread
    default HookPoint<PufferPuff> puff() {
        return HookPoint.none();
    }

    /** A shulker duplicates. */
    @AnyThread
    default HookPoint<ShulkerDuplicate> duplicate() {
        return HookPoint.none();
    }

    /** A player is cursed. */
    @AnyThread
    default HookPoint<GuardianCurse> guardianCurse() {
        return HookPoint.none();
    }

    /** A slime acts. */
    @AnyThread
    default HookPoint<SlimeAction> slime() {
        return HookPoint.none();
    }

    /** A slime splits. */
    @AnyThread
    default HookPoint<SlimeSplit> split() {
        return HookPoint.none();
    }

    /** A witch uses a potion. */
    @AnyThread
    default HookPoint<WitchPotion> witch() {
        return HookPoint.none();
    }

    /** A turtle heads home. */
    @AnyThread
    default HookPoint<TurtleHome> turtleHome() {
        return HookPoint.none();
    }

    /** A turtle digs or lays. */
    @AnyThread
    default HookPoint<TurtleEggs> turtleEggs() {
        return HookPoint.none();
    }

    /** A barter. */
    @AnyThread
    default HookPoint<PiglinBarter> barter() {
        return HookPoint.none();
    }

    /** A trade is learnt or restocked. */
    @AnyThread
    default HookPoint<VillagerTrade> villagerTrade() {
        return HookPoint.none();
    }

    /** A profession changes. */
    @AnyThread
    default HookPoint<ProfessionChange> profession() {
        return HookPoint.none();
    }

    /** The dragon changes phase. */
    @AnyThread
    default HookPoint<DragonPhase> dragonPhase() {
        return HookPoint.none();
    }

    /** Breath or fireball. */
    @AnyThread
    default HookPoint<DragonBreath> dragonBreath() {
        return HookPoint.none();
    }

    /** A mob jumps. Hot. */
    @AnyThread
    default HookPoint<EntityJump> jump() {
        return HookPoint.none();
    }

    /** A mob moved. Very hot. */
    @AnyThread
    default HookPoint<EntityMove> move() {
        return HookPoint.none();
    }

    /** An entity is in a block. Very hot. */
    @AnyThread
    default HookPoint<InsideBlock> insideBlock() {
        return HookPoint.none();
    }

    /** Air changes. Hot. */
    @AnyThread
    default HookPoint<AirChange> air() {
        return HookPoint.none();
    }

    /** A mob is about to be created. Hot. */
    @AnyThread
    default HookPoint<PreSpawn> preSpawn() {
        return HookPoint.none();
    }

    /** A path is searched. Hot. */
    @AnyThread
    default HookPoint<EntityPathfind> path() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static MobHooks none() {
        return new MobHooks() {};
    }
}
