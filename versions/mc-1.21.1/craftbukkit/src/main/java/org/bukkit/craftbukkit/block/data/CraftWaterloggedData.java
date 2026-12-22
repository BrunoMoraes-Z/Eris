// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block.data;

import dev.brms.eris.mc1211.paper.ErisServer;
import java.util.Set;
import org.bukkit.block.data.Waterlogged;

/** {@link CraftBlockData} of a state with a {@code waterlogged} property. */
public class CraftWaterloggedData extends CraftBlockData implements Waterlogged {

    public CraftWaterloggedData(ErisServer server, String state, Set<String> explicit) {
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
