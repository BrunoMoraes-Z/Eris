// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.block.data.BlockData;

/** A falling block wrapper that is told the state it carries, which the bridge does not give. */
public interface FallingBlockData {

    void known(BlockData state);
}
