// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of entities that change blocks (ADR-045), reached through {@link
 * EntityHooks#entityWorld()}. All fire on the main thread, at the action site, after every mod had
 * its say, so a cancel is final. Each is subscribed only while a plugin listens to a matching
 * Bukkit event. A {@code FakePlayer} never fires them (ADR-016); every other entity does, a real
 * player included.
 */
public interface EntityWorldHooks {

    /** An entity is about to change or remove a block. */
    @AnyThread
    default HookPoint<EntityBlockChange> changeBlock() {
        return HookPoint.none();
    }

    /** An entity is about to act on a block by touching it: trampling, crushing an egg. */
    @AnyThread
    default HookPoint<EntityBlockUse> useBlock() {
        return HookPoint.none();
    }

    /** An entity is about to form a block: a snow trail, frosted ice, a wither rose. */
    @AnyThread
    default HookPoint<EntityBlockForm> formBlock() {
        return HookPoint.none();
    }

    /** Hooks that never fire: the default of a platform without them. Stateless and shared. */
    @AnyThread
    static EntityWorldHooks none() {
        return NoEntityWorldHooks.INSTANCE;
    }
}
