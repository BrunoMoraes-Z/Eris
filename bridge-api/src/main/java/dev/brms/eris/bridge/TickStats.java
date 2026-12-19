// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Server tick health.
 *
 * @param tps1 ticks per second averaged over one minute, capped at 20
 * @param tps5 over five minutes
 * @param tps15 over fifteen minutes
 * @param mspt the average milliseconds per tick of the latest window
 */
public record TickStats(double tps1, double tps5, double tps15, double mspt) {}
