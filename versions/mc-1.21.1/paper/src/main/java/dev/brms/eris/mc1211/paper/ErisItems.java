// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EnchantmentInfo;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemTypeInfo;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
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
     * the game object, so an edit counts, as on Paper. Outside an event a read is a detached copy.
     */
    final class HeldStack {
        private final EntityBridge entity;
        private final HeldStack outer;
        // The object the entity held when the event began, and the one it holds now; the same one
        // until a plugin sets another stack. Null until a plugin reads it.
        private ShownObject original;
        private ShownObject current;
        private ItemSnapshot seen;
        private boolean set;
        private int fits = -1;

        private HeldStack(EntityBridge entity, HeldStack outer) {
            this.entity = entity;
            this.outer = outer;
        }

        /**
         * From now on the first object shows only what fits, as Paper lowers the ground stack
         * before the second and third pickup event.
         */
        void show(int count) {
            fits = count;
            if (original != null) {
                original.write(original.read().withCount(count));
            }
        }

        private ItemStack view() {
            if (current == null) {
                seen = entitySnapshot(entity);
                current = new ShownObject(server, entity, seen);
                if (!set) {
                    original = current;
                    if (fits >= 0) {
                        current.write(seen.withCount(fits));
                    }
                }
            }
            return server.objects().mirror(new ShownStack(current));
        }

        private void replaced() {
            current = null;
            set = true;
        }

        /**
         * Ends an item event. Paper gives the first object its count back once something fit,
         * unless the pickup goes on with another stack.
         *
         * @param count that count, or -1 when the second event was not reached
         * @param cancelled whether a plugin refused the pickup
         */
        void release(int count, boolean cancelled) {
            held = outer;
            if (original != null && count >= 0 && (cancelled || !set)) {
                original.write(original.read().withCount(count));
            }
            write();
            if (current != null) {
                current.follow();
                followers.add(current);
            }
        }

        /**
         * Ends an arrow event. The item of the event is in no world, so nothing follows it; an
         * allowed pickup moves its stack into the inventory, which leaves the object empty.
         */
        void releaseArrow(boolean cancelled) {
            held = outer;
            write();
            if (!cancelled && current != null) {
                current.write(current.read().withCount(0));
            }
        }

        /** A stack nobody edited is never written. */
        private void write() {
            if (current != null && !current.read().equals(seen)) {
                bridge().setEntityItem(entity, current.read());
            }
        }

        /** Forgets the edits: nothing is written. */
        void drop() {
            held = outer;
        }
    }

    // Objects that are still the stack of their entity; only as long as a plugin keeps a view.
    private final Set<ShownObject> followers = Collections.newSetFromMap(new WeakHashMap<>());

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
        ItemSnapshot snapshot = snapshotOf(stack);
        boolean main = server.isPrimaryThread();
        if (main && !followers.isEmpty()) {
            followers.removeIf(object -> {
                if (!object.entity().uuid().equals(entity.uuid())) {
                    return false;
                }
                object.leave();
                return true;
            });
        }
        bridge().setEntityItem(entity, snapshot);
        HeldStack open = held == null || !main ? null : heldFor(entity);
        if (open != null) {
            open.replaced();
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
