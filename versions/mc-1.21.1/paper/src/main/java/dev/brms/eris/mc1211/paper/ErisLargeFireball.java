// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedLargeFireball;

/**
 * A ghast's fireball ({@code minecraft:fireball}): a projectile that answers the {@code
 * LargeFireball} type, so a plugin that tests {@code instanceof Fireball} takes the branch it takes
 * on Paper. Direction is the velocity; yield, incendiary and display item answer the game's
 * defaults, and writing them is ignored or not implemented.
 *
 * <p>Public and non-final only so the CraftBukkit facade can delegate to it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisLargeFireball extends UnsupportedLargeFireball {

    private final ErisServer server;

    public ErisLargeFireball(ErisServer server, EntityBridge bridge) {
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
