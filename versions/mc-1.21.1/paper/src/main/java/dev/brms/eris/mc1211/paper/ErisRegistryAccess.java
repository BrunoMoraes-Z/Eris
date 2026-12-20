// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedRegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemType;

/**
 * The service {@code RegistryAccess.registryAccess()} finds through {@code ServiceLoader} (file
 * {@code META-INF/services/io.papermc.paper.registry.RegistryAccess}). Without it {@code Registry}
 * and {@code Enchantment} fail at class initialisation (ADR-020).
 */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
public final class ErisRegistryAccess extends UnsupportedRegistryAccess {

    private static ErisServer server() {
        return (ErisServer) org.bukkit.Bukkit.getServer();
    }

    @Override
    public Registry getRegistry(Class type) {
        if (type == Enchantment.class) {
            ErisServer server = server();
            return new ErisRegistry(
                    server, ItemBridge.ENCHANTMENTS, key -> server.items().enchantment(key));
        }
        if (type == ItemType.class) {
            return items();
        }
        if (type == org.bukkit.block.BlockType.class) {
            return blocks();
        }
        return ErisRegistry.empty();
    }

    @Override
    public Registry getRegistry(RegistryKey key) {
        if (key == RegistryKey.ITEM) {
            return items();
        }
        if (key == RegistryKey.BLOCK) {
            return blocks();
        }
        if (key == RegistryKey.MENU) {
            ErisServer server = server();
            return new ErisRegistry(server, ItemBridge.MENUS, menu -> new ErisMenuType(menu));
        }
        return ErisRegistry.empty();
    }

    private static ErisRegistry items() {
        ErisServer server = server();
        return new ErisRegistry(server, ItemBridge.ITEMS, key -> new ErisItemType(server, key));
    }

    private static ErisRegistry blocks() {
        ErisServer server = server();
        return new ErisRegistry(server, ItemBridge.BLOCKS, key -> new ErisBlockType(server, key));
    }
}
