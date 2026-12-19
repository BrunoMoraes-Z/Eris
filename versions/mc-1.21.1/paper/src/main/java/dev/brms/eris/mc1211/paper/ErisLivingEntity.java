// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedLivingEntity;

/**
 * A {@code LivingEntity} backed by a {@link LivingEntityBridge}: health on top of {@link
 * ErisEntity}. Attributes, effects, equipment and AI throw a clear {@link
 * UnsupportedOperationException} until the bridge carries them. Public and non-final only so the
 * CraftBukkit facade can extend it.
 */
@SuppressWarnings({"unchecked", "this-escape"}) // erased stubs; subclasses are the facade
public class ErisLivingEntity extends UnsupportedLivingEntity {

    private final LivingEntityBridge living;

    protected ErisLivingEntity(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.living = bridge;
    }

    @Override
    public double getHealth() {
        return living.health();
    }

    @Override
    public void setHealth(double health) {
        double max = living.maxHealth();
        if (health < 0 || health > max) {
            throw new IllegalArgumentException(
                    "Health value (" + health + ") must be between 0 and " + max);
        }
        AsyncGuard.run(erisServer(), "LivingEntity#setHealth", () -> living.setHealth(health));
    }

    @Override
    public double getMaxHealth() {
        return living.maxHealth();
    }
}
