// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CrossbowLoad;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemUseHooks;
import dev.brms.eris.bridge.ProjectileLaunch;
import dev.brms.eris.bridge.ReadyArrow;

/**
 * The one {@link ItemUseHooks} of the platform: it only hands each hook to the class of its track.
 */
final class ErisPlayerItemHooks implements ItemUseHooks {

    private final ErisGameBridge bridge;

    ErisPlayerItemHooks(ErisGameBridge bridge) {
        this.bridge = bridge;
    }

    // ADR-071 track I3: shots.

    @Override
    public HookPoint<ProjectileLaunch> launch() {
        return bridge.shots().launch();
    }

    @Override
    public HookPoint<ReadyArrow> readyArrow() {
        return bridge.shots().readyArrow();
    }

    @Override
    public HookPoint<CrossbowLoad> loadCrossbow() {
        return bridge.shots().loadCrossbow();
    }
}
