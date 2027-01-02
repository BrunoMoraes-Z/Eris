// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CreeperIgnite;
import dev.brms.eris.bridge.EndermanEscape;
import dev.brms.eris.bridge.EndermanStare;
import dev.brms.eris.bridge.EntityToggle;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.HorseJump;
import dev.brms.eris.bridge.MobAnger;
import dev.brms.eris.bridge.MobHooks;
import dev.brms.eris.bridge.PoseChange;

/**
 * The one {@link MobHooks} of the platform: it only hands each hook to the class of its track. A
 * hook of a track that has not landed keeps the silent default.
 */
final class ErisMobHooks implements MobHooks {

    // ADR-071 track E2: movement states.
    private final ErisMobMovementHooks movement;

    ErisMobHooks(ErisGameBridge bridge, System.Logger logger) {
        this.movement = new ErisMobMovementHooks(bridge, logger);
    }

    void close() {
        movement.close();
    }

    @Override
    public HookPoint<EntityToggle> glide() {
        return movement.glide();
    }

    @Override
    public HookPoint<EntityToggle> swim() {
        return movement.swim();
    }

    @Override
    public HookPoint<PoseChange> pose() {
        return movement.pose();
    }

    @Override
    public HookPoint<HorseJump> horseJump() {
        return movement.horseJump();
    }

    @Override
    public HookPoint<CreeperIgnite> ignite() {
        return movement.ignite();
    }

    @Override
    public HookPoint<MobAnger> anger() {
        return movement.anger();
    }

    @Override
    public HookPoint<EndermanStare> stare() {
        return movement.stare();
    }

    @Override
    public HookPoint<EndermanEscape> escape() {
        return movement.escape();
    }
}
