// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.Set;
import org.bukkit.block.data.Waterlogged;

/**
 * The block data of any state with a {@code waterlogged} property. Protection plugins branch on the
 * interface: GriefPrevention 16.18.5 lets a visitor take the water out of a waterlogged block in a
 * claim when {@code instanceof Waterlogged} is false.
 */
final class ErisWaterloggedData extends ErisBlockData implements Waterlogged {

    ErisWaterloggedData(ErisServer server, String state, Set<String> explicit) {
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

    @Override
    public ErisWaterloggedData clone() {
        return (ErisWaterloggedData) super.clone();
    }
}
