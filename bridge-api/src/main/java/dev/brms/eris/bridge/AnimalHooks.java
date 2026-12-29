// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of animals (ADR-071), reached through {@link EntityHooks#animals()}. All fire on the
 * server thread. Each is subscribed only while a plugin listens to a matching Bukkit event.
 */
public interface AnimalHooks {

    /** A child is born. */
    @AnyThread
    default HookPoint<EntityBreed> breed() {
        return HookPoint.none();
    }

    /** Love mode starts. */
    @AnyThread
    default HookPoint<EnterLove> love() {
        return HookPoint.none();
    }

    /** Eggs are fertilised. */
    @AnyThread
    default HookPoint<FertilizeEgg> fertilize() {
        return HookPoint.none();
    }

    /** An entity is dyed. */
    @AnyThread
    default HookPoint<EntityDye> dye() {
        return HookPoint.none();
    }

    /** Wool regrows. */
    @AnyThread
    default HookPoint<SheepRegrow> regrow() {
        return HookPoint.none();
    }

    /** Sitting changes. */
    @AnyThread
    default HookPoint<EntitySit> sit() {
        return HookPoint.none();
    }

    /** A pet died. */
    @AnyThread
    default HookPoint<PetDeathMessage> petDeath() {
        return HookPoint.none();
    }

    /** An entity enters a block. */
    @AnyThread
    default HookPoint<EnterBlock> enterBlock() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static AnimalHooks none() {
        return new AnimalHooks() {};
    }
}
