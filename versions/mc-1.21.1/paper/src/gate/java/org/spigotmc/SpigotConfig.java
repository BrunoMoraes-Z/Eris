// SPDX-License-Identifier: GPL-3.0-only

package org.spigotmc;

/**
 * A marker for the plugins whose compatibility decision says "spigot-config" (ADR-035 Amendment E):
 * ProtocolLib loads this class by name ({@code Util.SPIGOT}) to decide that the server is Spigot,
 * and never reads a member. Paper build 133's class is public with a public constructor and many
 * static fields; this stub is deliberately empty, because widening it to other plugins would need
 * at least {@code public static boolean bungee} and a value that agrees with the real proxy
 * setting. The plugin loader defines it from the {@code eris-gate-stubs} resource for the deciding
 * plugin only. It has no link to Minecraft.
 */
public class SpigotConfig {

    public SpigotConfig() {}
}
