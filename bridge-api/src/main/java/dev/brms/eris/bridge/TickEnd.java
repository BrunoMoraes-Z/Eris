// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A server tick ended (ADR-070). */
public record TickEnd(int tick, double millis, long nanosLeft) {}
