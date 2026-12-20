// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedProjectile;

/**
 * A {@code Projectile} (an arrow, a snowball, a fireball). Plugins branch on these types with
 * {@code instanceof} (GriefPrevention protects livestock by {@code Animals}); the members they add
 * to the entity chain throw a clear {@link UnsupportedOperationException} until the bridge carries
 * them. Picked by {@link ErisObjects} from the API's class of the entity type, so a mod's entity
 * (no API class) stays a plain living entity. Known difference: under the CraftBukkit facade an
 * entity keeps the facade's class.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
final class ErisProjectile extends UnsupportedProjectile {

    ErisProjectile(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
