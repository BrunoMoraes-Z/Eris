// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Who owns a root command label (ADR-034). */
public enum CommandOwner {
    /** No root command has the label. */
    NONE,
    /** Registered by Minecraft itself. */
    VANILLA,
    /** Registered by a mod, NeoForge's own commands included. */
    MOD,
    /** Registered by a plugin through {@link CommandBridge#register}. */
    PLUGIN
}
