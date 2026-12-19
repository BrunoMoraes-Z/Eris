// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.boundary;

/**
 * A snapshot of a boundary's counters.
 *
 * @param calls calls into plugin code
 * @param failures calls that threw
 * @param slowCalls calls slower than the slow-call threshold
 * @param totalNanos time spent in plugin code
 * @param maxNanos the slowest single call
 * @param tripped whether the boundary has disabled its plugin
 */
public record BoundaryStats(
        long calls,
        long failures,
        long slowCalls,
        long totalNanos,
        long maxNanos,
        boolean tripped) {}
