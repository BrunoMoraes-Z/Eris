// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Entity hook points (M2 basics). All fire on the main thread. */
public interface EntityHooks {

    @AnyThread
    HookPoint<EntitySpawn> spawn();

    @AnyThread
    HookPoint<EntityDeath> death();

    /** Game-originated teleports only; see {@link EntityTeleport}. */
    @AnyThread
    HookPoint<EntityTeleport> teleport();

    /** Entities that change blocks (ADR-045). Default: hooks that never fire. */
    @AnyThread
    default EntityWorldHooks entityWorld() {
        return EntityWorldHooks.none();
    }

    /** A real player is about to place a painting or an item frame (ADR-039). */
    @AnyThread
    default HookPoint<HangingPlace> hangingPlace() {
        return HookPoint.none();
    }

    /** A painting or an item frame is about to break (ADR-039). Every source. */
    @AnyThread
    default HookPoint<HangingBreak> hangingBreak() {
        return HookPoint.none();
    }

    /** Damage is about to act on a frame's item, a crystal or a stand (ADR-039). Every source. */
    @AnyThread
    default HookPoint<ObjectDamage> objectDamage() {
        return HookPoint.none();
    }

    /** A living entity is about to regain health (ADR-043). Every source. */
    @AnyThread
    default HookPoint<HealthRegain> regainHealth() {
        return HookPoint.none();
    }

    /** A real player or a dispenser is about to shear an entity (ADR-043). */
    @AnyThread
    default HookPoint<EntityShear> shear() {
        return HookPoint.none();
    }

    /** A real player died and still holds the whole inventory (ADR-044). */
    @AnyThread
    default HookPoint<PlayerDeath> playerDeath() {
        return HookPoint.none();
    }

    /** Two item entities are about to become one (ADR-044). Every source. */
    @AnyThread
    default HookPoint<ItemMerge> itemMerge() {
        return HookPoint.none();
    }

    /** An item entity is about to disappear because of its age (ADR-044). */
    @AnyThread
    default HookPoint<ItemDespawn> itemDespawn() {
        return HookPoint.none();
    }

    /** Vehicles and riding (ADR-062). Default: hooks that never fire. */
    @AnyThread
    default VehicleHooks vehicles() {
        return VehicleHooks.none();
    }

    /** Changes of an entity's state that plugins may refuse (ADR-050). */
    @AnyThread
    default EntityStateHooks entityState() {
        return EntityStateHooks.none();
    }

    /** Shooting and what projectiles do where they land (ADR-065). Default: never fires. */
    @AnyThread
    default ProjectileHooks projectiles() {
        return ProjectileHooks.none();
    }

    /** An entity was added (ADR-071). Hot. */
    @AnyThread
    default HookPoint<EntityAdded> added() {
        return HookPoint.none();
    }

    /** An entity left a world (ADR-071). Hot. */
    @AnyThread
    default HookPoint<EntityRemovedFromWorld> removed() {
        return HookPoint.none();
    }

    /** An entity is removed (ADR-071). Hot. */
    @AnyThread
    default HookPoint<EntityDiscard> discarded() {
        return HookPoint.none();
    }

    /** An entity is about to be leashed (ADR-071). */
    @AnyThread
    default HookPoint<EntityLeash> leash() {
        return HookPoint.none();
    }

    /** A lead is about to come off (ADR-071). */
    @AnyThread
    default HookPoint<EntityUnleash> unleash() {
        return HookPoint.none();
    }

    /** An entity drops an item (ADR-071). */
    @AnyThread
    default HookPoint<EntityDropItem> dropItem() {
        return HookPoint.none();
    }

    /** Effects, blasts and pushes (ADR-071). Default: hooks that never fire. */
    @AnyThread
    default CombatHooks combat() {
        return CombatHooks.none();
    }

    /** Animals (ADR-071). Default: hooks that never fire. */
    @AnyThread
    default AnimalHooks animals() {
        return AnimalHooks.none();
    }

    /** Mob behaviour (ADR-071). Default: hooks that never fire. */
    @AnyThread
    default MobHooks mobs() {
        return MobHooks.none();
    }
}
