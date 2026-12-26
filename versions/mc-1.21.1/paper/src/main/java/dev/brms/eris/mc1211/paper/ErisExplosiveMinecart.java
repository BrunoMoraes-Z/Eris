// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedExplosiveMinecart;
import org.bukkit.Material;

/**
 * A TNT minecart ({@code minecraft:tnt_minecart}), so that a protection plugin recognises it as an
 * {@code ExplosiveMinecart}, in explosion events too. The members of {@code Minecart} are those of
 * {@link ErisMinecart}. A mod's cart is a {@code Minecart} only, one that extends this cart too.
 *
 * <p>Known differences from Paper: the fuse members, {@code ignite} and {@code explode} throw,
 * because {@code bridge-api} has no contract for them yet.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public final class ErisExplosiveMinecart extends UnsupportedExplosiveMinecart {

    public ErisExplosiveMinecart(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }

    /** Fixed by the class of the cart, as Paper's {@code CraftMinecart} answers it. */
    @Override
    public Material getMinecartMaterial() {
        return Material.TNT_MINECART;
    }
}
