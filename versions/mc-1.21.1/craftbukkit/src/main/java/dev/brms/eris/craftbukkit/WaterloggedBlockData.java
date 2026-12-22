// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import dev.brms.eris.mc1211.paper.ErisServer;
import java.util.Set;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.craftbukkit.block.data.CraftBlockData;

/**
 * {@link CraftBlockData} of a state with a {@code waterlogged} property. Outside {@code
 * org.bukkit.craftbukkit}, whose class names mirror Paper's, because Paper has no such class.
 */
final class WaterloggedBlockData extends CraftBlockData implements Waterlogged {

    WaterloggedBlockData(ErisServer server, String state, Set<String> explicit) {
        super(server, state, explicit);
    }

    @Override
    public boolean isWaterlogged() {
        return Boolean.parseBoolean(property("waterlogged"));
    }

    @Override
    public void setWaterlogged(boolean waterlogged) {
        setProperty("waterlogged", Boolean.toString(waterlogged));
    }
}
