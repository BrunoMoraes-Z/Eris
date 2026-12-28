// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** The spawn of a world changed (ADR-070). */
public record SpawnChanged(WorldBridge world, LocationRecord previous) {}
