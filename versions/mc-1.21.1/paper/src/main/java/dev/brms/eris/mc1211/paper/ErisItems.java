// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EnchantmentInfo;
import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemTypeInfo;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Items for the binding (ADR-020): the single place that maps snapshots to Bukkit stacks and a
 * stack's {@code Material} to a key. A modded item has its own constant ({@code ModdedMaterials});
 * without one {@link #materialOf} gives it the placeholder {@link #PLACEHOLDER}, and {@link
 * #keyOf(ItemStack)} (also published to plugins through {@code ErisItems.keyOf}) tells the real
 * identity.
 */
@SuppressWarnings({"deprecation", "removal", "cast"})
public final class ErisItems {

    /** The material a mod's item without a constant reports; changed only here. */
    static final Material PLACEHOLDER = Material.STRUCTURE_VOID;

    private final ErisServer server;
    private final ConcurrentHashMap<String, Enchantment> enchantments = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<ItemTypeInfo>> infos =
            new ConcurrentHashMap<>();

    ErisItems(ErisServer server) {
        this.server = server;
    }

    public ItemBridge bridge() {
        return server.bridge().items();
    }

    /** The real key of a stack's item, also for a modded item; empty stacks are air. */
    public static NamespacedKey keyOf(ItemStack stack) {
        ErisServer server = (ErisServer) org.bukkit.Bukkit.getServer();
        return NamespacedKey.fromString(server.items().snapshotOf(stack).typeKey());
    }

    @SuppressWarnings("deprecation")
    public Material materialOf(String key) {
        if (ItemSnapshot.EMPTY_KEY.equals(key)) {
            return Material.AIR;
        }
        Material vanilla = MaterialMapping.materialOf(key);
        return vanilla != null ? vanilla : PLACEHOLDER;
    }

    @SuppressWarnings("deprecation")
    public String keyOf(Material material) {
        return MaterialMapping.keyOf(material);
    }

    /** Facts about an item by key; empty when no item has that key. */
    Optional<ItemTypeInfo> info(String key) {
        return infos.computeIfAbsent(key, k -> bridge().item(k));
    }

    Enchantment enchantment(String key) {
        Enchantment known = enchantments.get(key);
        if (known != null) {
            return known;
        }
        Optional<EnchantmentInfo> info = bridge().enchantment(key);
        if (info.isEmpty()) {
            return null;
        }
        // Not computeIfAbsent: the first ErisEnchantment initialises Enchantment, whose constants
        // come back here. The first instance stored wins, as in ErisRegistry.
        Enchantment built = new ErisEnchantment(server, info.get());
        Enchantment first = enchantments.putIfAbsent(info.get().key(), built);
        return first == null ? built : first;
    }

    /** A detached Bukkit stack over a snapshot. */
    public ErisItemStack stack(ItemSnapshot snapshot) {
        return server.objects().itemStack(snapshot);
    }

    /** The snapshot of any Bukkit stack; null becomes the empty snapshot. */
    public ItemSnapshot snapshotOf(ItemStack stack) {
        if (stack == null) {
            return ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        }
        if (stack instanceof ErisItemStack erisStack) {
            return erisStack.snapshot();
        }
        // A plain ItemStack (one a plugin built) forwards to an ErisItemStack; read it through the
        // public API so any subclass or delegate works.
        Material type = stack.getType();
        if (type.isAir() || stack.getAmount() <= 0) {
            return ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        }
        ItemSnapshot base = ItemSnapshot.of(keyOf(type), stack.getAmount());
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof ErisItemMeta erisMeta) {
            ItemSnapshot data = erisMeta.data();
            String key =
                    type == PLACEHOLDER && !MaterialMapping.isVanilla(data.typeKey())
                            ? data.typeKey()
                            : base.typeKey();
            return new ItemSnapshot(
                    key, stack.getAmount(), data.set(), data.removed(), data.origin());
        }
        return base;
    }

    /**
     * Whether two snapshots are the same item ignoring the count. The text form of a component can
     * differ for equal data (JSON key order of a text component), so when the strings differ but
     * the item is the same the game decides.
     */
    boolean similar(ItemSnapshot a, ItemSnapshot b) {
        if (a.isEmpty() || b.isEmpty()) {
            return a.isEmpty() && b.isEmpty();
        }
        if (a.similarTo(b)) {
            return true;
        }
        if (!a.typeKey().equals(b.typeKey()) || !server.isPrimaryThread()) {
            return false;
        }
        return bridge().sameItemAndComponents(a, b);
    }

    /** The empty stack, never null. */
    ErisItemStack empty() {
        return stack(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
    }
}
