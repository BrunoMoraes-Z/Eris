// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedTileState;
import org.bukkit.persistence.PersistentDataContainer;

/**
 * The state of a block with a block entity (ADR-063): a {@code TileState}, so its persistent data
 * container can be used (ADR-019). Spawners, skulls, banners and the other blocks whose own data
 * the bridge does not carry answer this class, a mod's block entity included.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public class ErisTileState extends UnsupportedTileState {

    private final StateData pluginData;

    protected ErisTileState(
            ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed);
        this.pluginData = pluginData;
    }

    @Override
    public StateData stateData() {
        return pluginData;
    }

    @Override
    public PersistentDataContainer getPersistentDataContainer() {
        return pluginData.container();
    }

    @Override
    public boolean isSnapshot() {
        return !pluginData.isLive();
    }
}
