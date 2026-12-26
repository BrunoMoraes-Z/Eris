// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import net.minecraft.world.SimpleContainer;

/**
 * The storage of an inventory a plugin made ({@code Bukkit.createInventory}). No block, entity or
 * mod owns it, so its slots may be read and written from any thread, as on Paper (ADR-009 Amendment
 * E); every other container stays with the server thread. The class only marks that origin: it
 * behaves as {@link SimpleContainer}.
 */
final class PluginContainer extends SimpleContainer {

    PluginContainer(int size) {
        super(size);
    }
}
