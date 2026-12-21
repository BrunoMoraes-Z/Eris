// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Target: {@code MinecraftServer}. Reason (ADR-018 decision 1): ProtocolLib finds the server by
 * reflection ({@code FuzzyReflection.fromClass(MinecraftServer).getSingleton()}: the public static
 * no-argument method that returns the class), and neither vanilla nor NeoForge has one. This Mixin
 * only adds that accessor; it has no injection point, adds no field and changes no existing member,
 * so it cannot change behaviour. It is the one recorded exception to the ADR-012 M5 member rule
 * (six conditions, ADR-018).
 *
 * <p>Mixin 0.8.7 rejects a non-private static method in a Mixin ({@code checkMethodVisibility}), so
 * the method is declared {@code private}; {@link ErisMixinPlugin#postApply} makes it public on the
 * merged target class through the public {@code IMixinConfigPlugin} API. {@code silent = true}: a
 * same-signature member that already exists wins.
 */
@Mixin(value = MinecraftServer.class, priority = 1000)
abstract class MinecraftServerAccessorMixin {

    /** The running server, or {@code null} before start and after stop. */
    @Unique(silent = true)
    private static MinecraftServer getServer() {
        return ServerLifecycleHooks.getCurrentServer();
    }
}
