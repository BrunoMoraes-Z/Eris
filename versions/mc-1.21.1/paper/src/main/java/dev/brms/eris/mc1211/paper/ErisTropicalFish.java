// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedTropicalFish;

/**
 * A tropical fish (ADR-071 W1). Its own members cannot be read; writes are ignored with a warning.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisTropicalFish extends UnsupportedTropicalFish {

    public ErisTropicalFish(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // As ErisVillager: a write on a fish a plugin found is ignored, not an error.

    @Override
    public void setPattern(org.bukkit.entity.TropicalFish.Pattern pattern) {
        erisServer().objects().ignoreWrite("TropicalFish#setPattern");
    }

    @Override
    public void setBodyColor(org.bukkit.DyeColor color) {
        erisServer().objects().ignoreWrite("TropicalFish#setBodyColor");
    }

    @Override
    public void setPatternColor(org.bukkit.DyeColor color) {
        erisServer().objects().ignoreWrite("TropicalFish#setPatternColor");
    }
}
