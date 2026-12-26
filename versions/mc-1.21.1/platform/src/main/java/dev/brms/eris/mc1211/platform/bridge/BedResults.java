// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BedEnter;
import net.minecraft.world.entity.player.Player;

/** The bridge name of the game's answer to a sleep attempt. */
final class BedResults {

    private BedResults() {}

    static BedEnter.Result of(Player.BedSleepingProblem problem) {
        if (problem == null) {
            return BedEnter.Result.OK;
        }
        return switch (problem) {
            case NOT_POSSIBLE_HERE -> BedEnter.Result.NOT_POSSIBLE_HERE;
            case NOT_POSSIBLE_NOW -> BedEnter.Result.NOT_POSSIBLE_NOW;
            case TOO_FAR_AWAY -> BedEnter.Result.TOO_FAR_AWAY;
            case OBSTRUCTED -> BedEnter.Result.OBSTRUCTED;
            case NOT_SAFE -> BedEnter.Result.NOT_SAFE;
            // Mods may add values to the enum.
            default -> BedEnter.Result.OTHER_PROBLEM;
        };
    }
}
