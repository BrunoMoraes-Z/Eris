// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A vehicle was ticked (ADR-070). Hot: every vehicle, every tick. */
public record VehicleTick(EntityBridge vehicle) {}
