// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What an entity stands in, as the game computes it now (ADR-072).
 *
 * @param water whether it touches water
 * @param rain whether rain falls on it
 * @param bubbleColumn whether it is in a bubble column
 * @param powderSnow whether it is in powder snow, or was in the last tick
 */
public record Wetness(boolean water, boolean rain, boolean bubbleColumn, boolean powderSnow) {
    /** Nothing of it. */
    public static final Wetness DRY = new Wetness(false, false, false, false);
}
