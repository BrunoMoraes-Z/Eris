// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** The family a permission provider belongs to (ADR-014). */
public enum ProviderKind {
    /** Mod-side systems: the NeoForge {@code PermissionAPI} handler, FTB Ranks and similar. */
    MOD,
    /** Plugin-side systems: attachments, LuckPerms or Vault style providers, plugin.yml data. */
    PLUGIN,
    /** Operator status and node defaults; the last resort so operators are never locked out. */
    DEFAULT
}
