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

    public ErisSmallFireball(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
