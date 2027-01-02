// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSmallFireball;

/**
 * A blaze's or a dispenser's fireball ({@code minecraft:small_fireball}): a projectile that answers
 * the {@code SmallFireball} type, so a plugin that tests {@code instanceof Fireball} takes the
 * branch it takes on Paper. The members of the fireball interfaces themselves (direction, yield,
 * incendiary, display item) are not implemented and say so when called.
 *
 * <p>Public and non-final only so the CraftBukkit facade can delegate to it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisSmallFireball extends UnsupportedSmallFireball {

    private final ErisServer server;

    public ErisSmallFireball(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public float getYield() {
        return 1.0F;
    }

    @Override
    public boolean isIncendiary() {
        return true;
    }

    @Override
    public void setYield(float value) {
        server.objects().ignoreWrite("Fireball#setYield");
    }

    @Override
    public void setIsIncendiary(boolean value) {
        server.objects().ignoreWrite("Fireball#setIsIncendiary");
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

    @Override
    public org.bukkit.inventory.ItemStack getDisplayItem() {
        return new org.bukkit.inventory.ItemStack(org.bukkit.Material.FIRE_CHARGE);
    }
}
