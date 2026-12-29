// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The root commands a player's client is about to be told (ADR-069). Hiding is not a permission: a
 * hidden command still runs when typed. Main thread; a handler must not retain the instance.
 */
public final class PlayerCommandList {

    private final PlayerBridge player;
    private final List<String> labels;
    private final Set<String> hidden = new LinkedHashSet<>();

    /**
     * @param labels in the order of the tree, mods' and namespaced labels included
     */
    public PlayerCommandList(PlayerBridge player, List<String> labels) {
        this.player = Objects.requireNonNull(player, "player");
        this.labels = List.copyOf(labels);
    }

    public PlayerBridge player() {
        return player;
    }

    /** Unmodifiable. */
    public List<String> labels() {
        return labels;
    }

    /** Hides a label; one that is not in the list is ignored. */
    public void hide(String label) {
        if (labels.contains(label)) {
            hidden.add(label);
        }
    }

    /** The hidden labels, unmodifiable. */
    public Set<String> hidden() {
        return Collections.unmodifiableSet(hidden);
    }
}
