// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedDragonFireball;
import org.bukkit.util.Vector;

/**
 * A dragon's fireball (ADR-071 W2). Yield and incendiary are the values Paper 1.21.1 gives every
 * hurting projectile and nothing on Eris changes them; the direction is the movement, as {@code
 * CraftFireball}.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisDragonFireball extends UnsupportedDragonFireball {

    private final ErisServer server;

    public ErisDragonFireball(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    @Override
    public float getYield() {
        return 1.0F;
    }

    @Override
    public boolean isIncendiary() {
        return true;
    }

    @Override
    public void setYield(float yield) {
        server.objects().ignoreWrite("DragonFireball#setYield");
    }

    @Override
    public void setIsIncendiary(boolean incendiary) {
        server.objects().ignoreWrite("DragonFireball#setIsIncendiary");
    }

    @Override
    public Vector getDirection() {
        return getVelocity();
    }

    @Override
    public Vector getAcceleration() {
        return getVelocity();
    }
}
