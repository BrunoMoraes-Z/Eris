// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * The game checked whether a block may be placed. Main thread; a handler must not retain the
 * instance.
 */
public final class BlockCanBuild {

    private final Optional<PlayerBridge> player;
    private final BlockRef block;
    private final String state;
    private final boolean offHand;
    private boolean buildable;

    public BlockCanBuild(
            Optional<PlayerBridge> player,
            BlockRef block,
            String state,
            boolean offHand,
            boolean buildable) {
        this.player = Objects.requireNonNull(player, "player");
        this.block = Objects.requireNonNull(block, "block");
        this.state = Objects.requireNonNull(state, "state");
        this.offHand = offHand;
        this.buildable = buildable;
    }

    public Optional<PlayerBridge> player() {
        return player;
    }

    public BlockRef block() {
        return block;
    }

    public String state() {
        return state;
    }

    public boolean offHand() {
        return offHand;
    }

    public boolean buildable() {
        return buildable;
    }

    public void buildable(boolean buildable) {
        this.buildable = buildable;
    }
}
