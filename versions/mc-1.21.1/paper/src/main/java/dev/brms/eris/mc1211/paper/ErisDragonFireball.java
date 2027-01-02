// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedDragonFireball;

/**
 * A dragon's fireball (ADR-071 W2). Paper never reads yield or incendiary for it, so the wrapper
 * keeps them; direction, acceleration and power are the velocity.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisDragonFireball extends UnsupportedDragonFireball {

    private final ErisServer server;

    public ErisDragonFireball(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    private volatile float yield = 1.0F;
    private volatile boolean incendiary = true;

    @Override
    public float getYield() {
        return yield;
    }

    @Override
    public boolean isIncendiary() {
        return incendiary;
    }

    @Override
    public void setYield(float value) {
        this.yield = value;
    }

    @Override
    public void setIsIncendiary(boolean value) {
        this.incendiary = value;
    }

    @Override
    public org.bukkit.util.Vector getDirection() {
        return getVelocity();
    }

    @Override
    public org.bukkit.util.Vector getAcceleration() {
        return getVelocity();
    }

    @Override
    public org.bukkit.util.Vector getPower() {
        return getVelocity();
    }
}
