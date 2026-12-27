// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EnchantmentInfo;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemTypeInfo;
import java.util.concurrent.atomic.AtomicReference;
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

    // The item entity whose stack a running pickup event shows; main thread.
    private HeldStack held;

    /**
     * The stack of an item entity while an event shows it (ADR-067): every read answers a mirror of
     * one value, so an edit counts, as with Paper's mirror of the game's stack. Outside an event a
     * read is a detached copy.
     */
    final class HeldStack {
        private final EntityBridge entity;
        private final HeldStack outer;
        private AtomicReference<ItemSnapshot> value;
        private ItemSnapshot seen;
        private boolean set;
        private int fits = -1;

        private HeldStack(EntityBridge entity, HeldStack outer) {
            this.entity = entity;
            this.outer = outer;
        }

        /**
         * From now on the stack shows only what fits, as Paper lowers the ground stack before the
         * second and third pickup event. A stack already set on the entity is left as it is.
         */
        void show(int count) {
            fits = count;
            if (value != null && !set) {
                value.set(value.get().withCount(count));
            }
        }

        private ItemStack view() {
            if (value == null) {
                seen = entitySnapshot(entity);
                value =
                        new AtomicReference<>(
                                fits >= 0 && !set ? seen.withCount(fits) : seen);
            }
            return server.objects().mirror(new ShownStack(value));
        }

        /**
         * Writes an edited stack to the entity; a stack nobody edited is never written, and one that
         * was set on the entity stays as set.
         *
         * @param count the count the stack keeps whatever a plugin did to it, or -1 to keep the
         *     edited one
         */
        void release(int count) {
            held = outer;
            if (value == null) {
                return;
            }
            ItemSnapshot now = value.get();
            if (count >= 0 && !set) {
                now = now.withCount(count);
            }
            if (!now.equals(seen)) {
                bridge().setEntityItem(entity, now);
            }
        }

        /** Forgets the edits: nothing is written. */
        void drop() {
            held = outer;
        }
    }

    private ItemSnapshot entitySnapshot(EntityBridge entity) {
        return bridge().entityItem(entity).orElse(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
    }

    HeldStack hold(EntityBridge entity) {
        held = new HeldStack(entity, held);
        return held;
    }

    private HeldStack heldFor(EntityBridge entity) {
        for (HeldStack each = held; each != null; each = each.outer) {
            if (each.entity.uuid().equals(entity.uuid())) {
                return each;
            }
        }
        return null;
    }

    /** {@code Item#getItemStack}. */
    public ItemStack entityStack(EntityBridge entity) {
        HeldStack open = held == null || !server.isPrimaryThread() ? null : heldFor(entity);
        return open != null ? open.view() : stack(entitySnapshot(entity));
    }

    /** {@code Item#setItemStack}. */
    public void entityStack(EntityBridge entity, ItemStack stack) {
        bridge().setEntityItem(entity, snapshotOf(stack));
        HeldStack open = held == null || !server.isPrimaryThread() ? null : heldFor(entity);
        if (open != null) {
            open.value = null;
            open.set = true;
        }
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
