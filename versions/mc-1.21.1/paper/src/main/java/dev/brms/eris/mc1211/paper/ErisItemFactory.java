// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedItemFactory;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** {@code ItemFactory} over the bridge's item parser and the binding's meta (ADR-020). */
@SuppressWarnings({"cast", "deprecation", "rawtypes", "removal", "unchecked"})
final class ErisItemFactory extends UnsupportedItemFactory {

    private final ErisServer server;

    ErisItemFactory(ErisServer server) {
        this.server = server;
    }

    @Override
    public ItemMeta getItemMeta(Material material) {
        if (material == null) {
            throw new IllegalArgumentException("Material cannot be null");
        }
        if (material == Material.AIR) {
            return null;
        }
        return ErisItemMeta.of(server, ItemSnapshot.of(server.items().keyOf(material), 1));
    }

    @Override
    public boolean isApplicable(ItemMeta meta, ItemStack stack) {
        return stack != null && isApplicable(meta, stack.getType());
    }

    @Override
    public boolean isApplicable(ItemMeta meta, Material material) {
        if (material == null || meta == null) {
            return false;
        }
        if (!(meta instanceof ErisItemMeta)) {
            throw new IllegalArgumentException(
                    "Meta of "
                            + meta.getClass().getName()
                            + " not created by "
                            + getClass().getName());
        }
        return material != Material.AIR
                && ((ErisItemMeta) meta).appliesTo(server.items().keyOf(material));
    }

    @Override
    public boolean equals(ItemMeta meta1, ItemMeta meta2) {
        if (meta1 == meta2) {
            return true;
        }
        boolean empty1 = meta1 == null || ((ErisItemMeta) meta1).isEmptyMeta();
        boolean empty2 = meta2 == null || ((ErisItemMeta) meta2).isEmptyMeta();
        // ItemStack#serialize leaves out a meta that equals null, and the meta of a mod item is
        // what names it (ADR-029 Amendment A, rule A4).
        if (meta1 == null && namesModItem(meta2) || meta2 == null && namesModItem(meta1)) {
            return false;
        }
        if (empty1 || empty2) {
            return empty1 && empty2;
        }
        return meta1.equals(meta2);
    }

    private static boolean namesModItem(ItemMeta meta) {
        return meta != null && !MaterialMapping.isVanilla(((ErisItemMeta) meta).data().typeKey());
    }

    @Override
    public ItemMeta asMetaFor(ItemMeta meta, ItemStack stack) {
        Material type = stack.getType();
        if (type == ErisItems.PLACEHOLDER) {
            // A modded stack reports the placeholder: ask for the item it really is.
            String key = server.items().snapshotOf(stack).typeKey();
            if (!ItemSnapshot.EMPTY_KEY.equals(key)) {
                return metaFor(erisMeta(meta), key);
            }
        }
        return asMetaFor(meta, type);
    }

    @Override
    public ItemMeta asMetaFor(ItemMeta meta, Material material) {
        if (material == null) {
            throw new IllegalArgumentException("Material cannot be null");
        }
        ErisItemMeta erisMeta = erisMeta(meta);
        if (material == Material.AIR) {
            return null;
        }
        String key = server.items().keyOf(material);
        String own = erisMeta.stored().typeKey();
        if (material == ErisItems.PLACEHOLDER && !MaterialMapping.isVanilla(own)) {
            key = own; // as setType: the placeholder of a modded item is that item
        }
        return metaFor(erisMeta, key);
    }

    private ErisItemMeta erisMeta(ItemMeta meta) {
        if (meta instanceof ErisItemMeta erisMeta) {
            return erisMeta;
        }
        throw new IllegalArgumentException(
                "Meta of "
                        + (meta == null ? null : meta.getClass().getName())
                        + " not created by "
                        + getClass().getName());
    }

    private ItemMeta metaFor(ErisItemMeta meta, String key) {
        ErisItemMeta result = ErisItemMeta.of(server, meta.dataFor(key).withType(key));
        result.copyPendingFlags(meta);
        return result;
    }

    @Override
    public Color getDefaultLeatherColor() {
        return Color.fromRGB(0xA06540);
    }

    @Override
    public ItemStack createItemStack(String input) {
        try {
            return server.items().stack(server.bridge().items().parse(input));
        } catch (IllegalArgumentException e) {
            throw e;
        }
    }

    @Override
    public String getI18NDisplayName(ItemStack stack) {
        return stack == null ? null : stack.getI18NDisplayName();
    }

    @Override
    public Component displayName(ItemStack stack) {
        return stack.displayName();
    }

    @Override
    public ItemStack ensureServerConversions(ItemStack stack) {
        return stack;
    }
}
