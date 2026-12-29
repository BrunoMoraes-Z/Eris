// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of what a player's client does (ADR-071), reached through {@link
 * PlayerHooks#input()}. All fire on the server thread. Each is subscribed only while a plugin
 * listens to a matching Bukkit event.
 */
public interface PlayerInputHooks {

    /** Sneaking, sprinting or flying is about to change. */
    @AnyThread
    default HookPoint<InputToggle> toggle() {
        return HookPoint.none();
    }

    /** An arm is about to swing. */
    @AnyThread
    default HookPoint<ArmSwing> swing() {
        return HookPoint.none();
    }

    /** The client settings changed. */
    @AnyThread
    default HookPoint<ClientOptionsChange> options() {
        return HookPoint.none();
    }

    /** A resource pack answer arrived. */
    @AnyThread
    default HookPoint<ResourcePackStatus> packStatus() {
        return HookPoint.none();
    }

    /** Recipe book settings changed. */
    @AnyThread
    default HookPoint<RecipeBookSettings> recipeBook() {
        return HookPoint.none();
    }

    /** An entity that does not exist was used or attacked. */
    @AnyThread
    default HookPoint<UnknownEntityUse> unknownEntity() {
        return HookPoint.none();
    }

    /** A player jumps. Hot. */
    @AnyThread
    default HookPoint<PlayerJump> jump() {
        return HookPoint.none();
    }

    /** A move was refused. */
    @AnyThread
    default HookPoint<PlayerFailMove> failMove() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static PlayerInputHooks none() {
        return new PlayerInputHooks() {};
    }
}
