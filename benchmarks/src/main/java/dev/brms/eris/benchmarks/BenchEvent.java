// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.benchmarks;

/** A stand-in event: the benchmarks measure dispatch, not any particular event type. */
record BenchEvent(int value) {}
