// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** An integer block position inside one world; the world is named by the event that carries it. */
public record BlockCoord(int x, int y, int z) {}
