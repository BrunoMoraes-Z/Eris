// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** The server resources were reloaded (ADR-070). */
public record Reloaded(boolean byCommand) {}
