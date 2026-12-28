// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A moving world border stopped (ADR-070). */
public record BorderFinish(WorldBridge world, double from, double to, double millis) {}
