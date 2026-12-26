// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemTypeInfo;
import dev.brms.eris.bridge.LiveStack;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Material;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.material.MaterialData;

/**
 * The real stack class of the binding (ADR-020). Bukkit's {@code ItemStack} of this API build only
 * forwards to a delegate it gets from {@code Material#asItemType}, so every plugin-visible stack
 * ends up here: either a stack of its own, or a view of a game stack object (ADR-049), as Paper's
 * {@code CraftItemStack}. A view is tied to the object and not to a slot: a write through it
 * changes the object wherever the game keeps it, and a slot that is given another stack leaves the
 * view with what it had.
 *
 * <p>Identity is the item key plus the component patch, not the {@code Material}: two modded items
 * without a constant share the placeholder material and never compare equal. Public and non-final
 * only for the CraftBukkit facade ({@code CraftItemStack}).
 *
 * <p>Saved in a configuration as {@code org.bukkit.inventory.ItemStack}, as Paper's {@code
 * CraftItemStack}. The annotation is not inherited: every subclass must repeat it.
 */
@DelegateDeserialization(ItemStack.class)
@SuppressWarnings({"cast", "deprecation", "removal"})
public class ErisItemStack extends ItemStack {

    /**
     * Where the data of a stack lives. The defaults are the rule of a cell that has nothing but its
     * snapshot, where an emptied stack stays empty.
     */
    public interface Cell {
        ItemSnapshot get();

        void set(ItemSnapshot snapshot);

        /** The item key, {@link ItemSnapshot#EMPTY_KEY} when empty. */
        default String typeKey() {
            ItemSnapshot now = get();
            return now.isEmpty() ? ItemSnapshot.EMPTY_KEY : now.typeKey();
        }

        /** The stack size, 0 when empty. */
        default int count() {
            ItemSnapshot now = get();
            return now.isEmpty() ? 0 : now.count();
        }

        default void setCount(int amount) {
            ItemSnapshot now = get();
            set(amount <= 0 || now.isEmpty() ? air() : now.withCount(amount));
        }

        /** Whether the count emptied a stack that still has its item and can come back. */
        default boolean emptied() {
            return false;
        }

        /** The cell of the stack after {@code setType(AIR)}. */
        default Cell toAir() {
            set(air());
            return this;
        }
    }

    private static ItemSnapshot air() {
        return ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
    }

    /** A stack of its own. At count 0 it keeps its content and reads as empty. */
    private static final class Own implements Cell {
        private volatile ItemSnapshot value;

        Own(ItemSnapshot value) {
            this.value = value;
        }

        @Override
        public ItemSnapshot get() {
            ItemSnapshot now = value;
            return now.isEmpty() ? air() : now;
        }

        @Override
        public void set(ItemSnapshot snapshot) {
            this.value = snapshot;
        }

        @Override
        public void setCount(int amount) {
            ItemSnapshot now = value;
            if (!ItemSnapshot.EMPTY_KEY.equals(now.typeKey())) {
                value = now.withCount(Math.max(0, amount));
            }
        }

        @Override
        public boolean emptied() {
            ItemSnapshot now = value;
            return now.count() == 0 && !ItemSnapshot.EMPTY_KEY.equals(now.typeKey());
        }
    }

    /** A view of a game stack object; type and amount are read without a snapshot. */
    private static final class Live implements Cell {
        private final LiveStack stack;

        Live(LiveStack stack) {
            this.stack = stack;
        }

        @Override
        public ItemSnapshot get() {
            return stack.get();
        }

        @Override
        public void set(ItemSnapshot snapshot) {
            stack.set(snapshot);
        }

        @Override
        public String typeKey() {
            return stack.typeKey();
        }

        @Override
        public int count() {
            return stack.count();
        }

        @Override
        public void setCount(int amount) {
            stack.setCount(Math.max(0, amount));
        }

        @Override
        public boolean emptied() {
            return stack.count() == 0;
        }

        /** The view lets the object go: the slot keeps its item, as on Paper. */
        @Override
        public Cell toAir() {
            return new Own(air());
        }
    }

    private static final Set<String> REFUSED = ConcurrentHashMap.newKeySet();

    private final ErisServer server;
    private volatile Cell cell;

    protected ErisItemStack(ErisServer server, ItemSnapshot snapshot) {
        super();
        this.server = server;
        this.cell = new Own(snapshot);
    }

    protected ErisItemStack(ErisServer server, Cell cell) {
        super();
        this.server = server;
        this.cell = cell;
    }

    protected ErisItemStack(ErisServer server, LiveStack stack) {
        super();
        this.server = server;
        this.cell = new Live(stack);
    }

    private ErisItems items() {
        return server.items();
    }

    /** The current data of the stack. */
    public final ItemSnapshot snapshot() {
        return cell.get();
    }

    final void snapshot(ItemSnapshot value) {
        cell.set(value);
    }

    // --- type and amount --------------------------------------------------------------------

    @Override
    public Material getType() {
        return items().materialOf(cell.typeKey());
    }

    @Override
    public void setType(Material type) {
        Preconditions.checkArgument(type != null, "Material cannot be null");
        if (type.isLegacy()) {
            type = Bukkit_fromLegacy(type);
        }
        if (type != getType()) {
            setData(null); // as Paper: data set by a plugin does not follow another type
        }
        if (type == Material.AIR) {
            cell = cell.toAir();
            return;
        }
        if (cell.emptied()) {
            return; // ADR-049: it stays empty; making one item appear would create items
        }
        ItemSnapshot now = snapshot();
        if (type == ErisItems.PLACEHOLDER
                && !now.isEmpty()
                && items().materialOf(now.typeKey()) == type) {
            // already a placeholder-typed (modded or structure void) stack: keep its identity
        } else {
            String key = items().keyOf(type);
            // As Paper, data only the old kind of meta understands does not follow the new type.
            ItemSnapshot data = now.isEmpty() ? now : ErisItemMeta.of(server, now).retypedData(key);
            snapshot(data.withType(key).withCount(Math.max(1, now.count())));
        }
    }

    private static Material Bukkit_fromLegacy(Material legacy) {
        return org.bukkit.Bukkit.getUnsafe().fromLegacy(legacy);
    }

    @Override
    public ItemStack withType(Material type) {
        ErisItemStack copy = items().stack(snapshot());
        copy.setType(type);
        return copy;
    }

    @Override
    public int getAmount() {
        return cell.count();
    }

    @Override
    public void setAmount(int amount) {
        cell.setCount(amount);
    }

    /**
     * As Paper's {@code CraftItemStack}: the data of the type, not what {@code setData} stored;
     * only an empty stack answers that.
     *
     * <p>Known differences from Paper: the data byte is 0, and see {@link
     * ErisUnsafeValues#toLegacy}.
     */
    @Override
    public MaterialData getData() {
        if (snapshot().isEmpty()) {
            return super.getData();
        }
        return org.bukkit.Bukkit.getUnsafe().toLegacy(getType()).getNewData((byte) 0);
    }

    /**
     * Bukkit's own, which checks the data class against the legacy material. Where {@link
     * ErisUnsafeValues#toLegacy} knows none for a type, the class cannot be checked and the data is
     * dropped, so that the call does not throw where Paper accepts it.
     */
    @Override
    public void setData(MaterialData data) {
        if (data != null
                && getType() != Material.AIR
                && org.bukkit.Bukkit.getUnsafe().toLegacy(getType()) == Material.LEGACY_AIR) {
            return;
        }
        super.setData(data);
    }

    @Override
    public short getDurability() {
        ItemMeta meta = getItemMeta();
        return meta instanceof ErisItemMeta erisMeta ? (short) erisMeta.getDamage() : 0;
    }

    @Override
    public void setDurability(short durability) {
        ItemMeta meta = getItemMeta();
        if (meta instanceof ErisItemMeta erisMeta) {
            erisMeta.setDamage(durability);
            setItemMeta(erisMeta);
        }
    }

    @Override
    public int getMaxStackSize() {
        ItemSnapshot now = snapshot();
        if (now.isEmpty()) {
            return -1;
        }
        String override = now.set().get("minecraft:max_stack_size");
        if (override != null) {
            return ((Number) Snbt.parse(override)).intValue();
        }
        return items().info(now.typeKey()).map(ItemTypeInfo::maxStackSize).orElse(64);
    }

    // --- identity ---------------------------------------------------------------------------

    @Override
    public String toString() {
        ItemSnapshot now = snapshot();
        StringBuilder out =
                new StringBuilder("ItemStack{").append(getType()).append(" x ").append(getAmount());
        if (getType() == ErisItems.PLACEHOLDER && !now.isEmpty()) {
            out.append(" [").append(now.typeKey()).append(']');
        }
        if (!now.set().isEmpty()) {
            out.append(", ").append(getItemMeta());
        }
        return out.append('}').toString();
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ItemStack other)) {
            return false;
        }
        ItemSnapshot mine = snapshot();
        ItemSnapshot theirs = items().snapshotOf(other);
        return mine.count() == theirs.count() && items().similar(mine, theirs)
                || mine.isEmpty() && theirs.isEmpty();
    }

    @Override
    public boolean isSimilar(ItemStack stack) {
        if (stack == null) {
            return false;
        }
        if (stack == this) {
            return true;
        }
        ItemSnapshot mine = snapshot();
        ItemSnapshot theirs = items().snapshotOf(stack);
        return items().similar(mine, theirs);
    }

    @Override
    public int hashCode() {
        int count = cell.count();
        // Equal stacks may differ in the text of a component, so hash type and count only.
        return count == 0 ? 0 : 31 * cell.typeKey().hashCode() + count;
    }

    @Override
    public ErisItemStack clone() {
        return items().stack(snapshot());
    }

    // --- meta -------------------------------------------------------------------------------

    @Override
    public ItemMeta getItemMeta() {
        ItemSnapshot now = snapshot();
        return now.isEmpty() ? null : ErisItemMeta.of(server, now);
    }

    @Override
    public boolean hasItemMeta() {
        ItemSnapshot now = snapshot();
        return !now.isEmpty() && !(now.set().isEmpty() && now.removed().isEmpty());
    }

    @Override
    public boolean setItemMeta(ItemMeta meta) {
        ItemSnapshot now = snapshot();
        if (now.isEmpty()) {
            return false;
        }
        if (meta == null) {
            snapshot(
                    new ItemSnapshot(now.typeKey(), now.count(), Map.of(), Set.of(), now.origin()));
            return true;
        }
        if (!(meta instanceof ErisItemMeta erisMeta)) {
            throw new IllegalArgumentException(
                    "Meta of " + meta.getClass().getName() + " is not an Eris item meta");
        }
        // Only a stack that really is the placeholder item takes the meta's: a modded stack
        // reports the same Material and must not turn into another modded item.
        String key = erisMeta.keyOnto(now.typeKey());
        if (!erisMeta.appliesTo(key)) {
            warnRefused(erisMeta.data().typeKey(), key);
            return false;
        }
        ItemSnapshot data = erisMeta.dataOnto(key);
        snapshot(new ItemSnapshot(key, now.count(), data.set(), data.removed(), now.origin()));
        return true;
    }

    /**
     * Callers, Bukkit's own deserialisation among them, ignore a refused meta, and the meta of a
     * mod item is all that names it: say so, once per pair of items.
     */
    private void warnRefused(String metaKey, String stackKey) {
        if (!ItemSnapshot.EMPTY_KEY.equals(metaKey)
                && !MaterialMapping.isVanilla(metaKey)
                && REFUSED.add(metaKey + " " + stackKey)) {
            server.getLogger()
                    .warning(
                            "Item meta of "
                                    + metaKey
                                    + " does not apply to "
                                    + stackKey
                                    + "; the stack was not changed");
        }
    }

    @Override
    public boolean editMeta(Consumer<? super ItemMeta> consumer) {
        return editMeta(ItemMeta.class, consumer);
    }

    @Override
    public <M extends ItemMeta> boolean editMeta(Class<M> metaClass, Consumer<? super M> consumer) {
        ItemMeta meta = getItemMeta();
        if (meta == null || !metaClass.isInstance(meta)) {
            return false;
        }
        consumer.accept(metaClass.cast(meta));
        return setItemMeta(meta);
    }

    @Override
    public boolean containsEnchantment(Enchantment enchantment) {
        return getEnchantmentLevel(enchantment) > 0;
    }

    @Override
    public int getEnchantmentLevel(Enchantment enchantment) {
        ItemMeta meta = getItemMeta();
        return meta == null ? 0 : meta.getEnchantLevel(enchantment);
    }

    @Override
    public Map<Enchantment, Integer> getEnchantments() {
        ItemMeta meta = getItemMeta();
        return meta == null ? Map.of() : meta.getEnchants();
    }

    @Override
    public void addEnchantments(Map<Enchantment, Integer> enchantments) {
        Preconditions.checkArgument(enchantments != null, "Enchantments cannot be null");
        enchantments.forEach(this::addEnchantment);
    }

    @Override
    public void addEnchantment(Enchantment enchantment, int level) {
        Preconditions.checkArgument(enchantment != null, "Enchantment cannot be null");
        if (level < enchantment.getStartLevel() || level > enchantment.getMaxLevel()) {
            throw new IllegalArgumentException(
                    "Enchantment level is either too low or too high (given "
                            + level
                            + ", bounds are "
                            + enchantment.getStartLevel()
                            + " to "
                            + enchantment.getMaxLevel()
                            + ")");
        }
        addUnsafeEnchantment(enchantment, level);
    }

    @Override
    public void addUnsafeEnchantments(Map<Enchantment, Integer> enchantments) {
        enchantments.forEach(this::addUnsafeEnchantment);
    }

    @Override
    public void addUnsafeEnchantment(Enchantment enchantment, int level) {
        editMeta(meta -> meta.addEnchant(enchantment, level, true));
    }

    @Override
    public int removeEnchantment(Enchantment enchantment) {
        int level = getEnchantmentLevel(enchantment);
        if (level > 0) {
            editMeta(meta -> meta.removeEnchant(enchantment));
        }
        return level;
    }

    @Override
    public void removeEnchantments() {
        editMeta(ItemMeta::removeEnchantments);
    }

    @Override
    public List<String> getLore() {
        ItemMeta meta = getItemMeta();
        return meta == null ? null : meta.getLore();
    }

    @Override
    public List<Component> lore() {
        ItemMeta meta = getItemMeta();
        return meta == null ? null : meta.lore();
    }

    @Override
    public void setLore(List<String> lore) {
        editMeta(meta -> meta.setLore(lore));
    }

    @Override
    public void lore(List<? extends Component> lore) {
        editMeta(meta -> meta.lore(lore));
    }

    @Override
    public void addItemFlags(ItemFlag... flags) {
        editMeta(meta -> meta.addItemFlags(flags));
    }

    @Override
    public void removeItemFlags(ItemFlag... flags) {
        editMeta(meta -> meta.removeItemFlags(flags));
    }

    @Override
    public Set<ItemFlag> getItemFlags() {
        ItemMeta meta = getItemMeta();
        return meta == null ? Set.of() : meta.getItemFlags();
    }

    @Override
    public boolean hasItemFlag(ItemFlag flag) {
        ItemMeta meta = getItemMeta();
        return meta != null && meta.hasItemFlag(flag);
    }

    // --- derived stacks ---------------------------------------------------------------------

    @Override
    public ItemStack asOne() {
        return asQuantity(1);
    }

    @Override
    public ItemStack asQuantity(int qty) {
        ErisItemStack copy = clone();
        copy.setAmount(qty);
        return copy;
    }

    @Override
    public ItemStack add() {
        return add(1);
    }

    @Override
    public ItemStack add(int qty) {
        setAmount(getAmount() + qty);
        return this;
    }

    @Override
    public ItemStack subtract() {
        return subtract(1);
    }

    @Override
    public ItemStack subtract(int qty) {
        setAmount(getAmount() - qty);
        return this;
    }

    @Override
    public boolean isEmpty() {
        return cell.count() == 0;
    }

    // --- serialisation -----------------------------------------------------------------------

    @Override
    public Map<String, Object> serialize() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("v", org.bukkit.Bukkit.getUnsafe().getDataVersion());
        result.put("type", getType().name());
        if (getAmount() != 1) {
            result.put("amount", getAmount());
        }
        ItemMeta meta = getItemMeta();
        // The meta of a mod item is what names it, so it is saved even when it is empty.
        if (meta instanceof ErisItemMeta erisMeta
                && (!erisMeta.isEmptyMeta()
                        || getType() == ErisItems.PLACEHOLDER
                        || !MaterialMapping.isVanilla(erisMeta.data().typeKey()))) {
            result.put("meta", meta);
        }
        return result;
    }

    @Override
    public String getTranslationKey() {
        return items().info(cell.typeKey())
                .map(ItemTypeInfo::translationKey)
                .orElse("block.minecraft.air");
    }

    @Override
    public String translationKey() {
        return getTranslationKey();
    }

    @Override
    public String getI18NDisplayName() {
        String path = cell.typeKey();
        path = path.substring(path.indexOf(':') + 1).replace('_', ' ');
        StringBuilder out = new StringBuilder();
        for (String word : path.split(" ")) {
            if (!word.isEmpty()) {
                out.append(Character.toUpperCase(word.charAt(0)))
                        .append(word.substring(1))
                        .append(' ');
            }
        }
        return out.toString().strip();
    }

    @Override
    public Component displayName() {
        ItemMeta meta = getItemMeta();
        Component name =
                meta != null && meta.hasDisplayName()
                        ? meta.displayName()
                        : Component.translatable(getTranslationKey());
        return Component.text()
                .append(Component.text("["))
                .append(name)
                .append(Component.text("]"))
                .build();
    }

    @Override
    public ItemStack ensureServerConversions() {
        return this;
    }

    // --- not provided yet -------------------------------------------------------------------

    @Override
    public ItemStack enchantWithLevels(int levels, boolean allowTreasure, Random random) {
        throw Unsupported.method("ItemStack#enchantWithLevels(int, boolean, Random)");
    }

    @Override
    public ItemStack enchantWithLevels(
            int levels,
            io.papermc.paper.registry.set.RegistryKeySet<Enchantment> keys,
            Random random) {
        throw Unsupported.method("ItemStack#enchantWithLevels(int, RegistryKeySet, Random)");
    }

    @Override
    public HoverEvent<HoverEvent.ShowItem> asHoverEvent(
            java.util.function.UnaryOperator<HoverEvent.ShowItem> op) {
        throw Unsupported.method("ItemStack#asHoverEvent(UnaryOperator)");
    }

    @Override
    public byte[] serializeAsBytes() {
        return org.bukkit.Bukkit.getUnsafe().serializeItem(this);
    }

    @Override
    public int getMaxItemUseDuration() {
        throw Unsupported.method("ItemStack#getMaxItemUseDuration()");
    }

    @Override
    public int getMaxItemUseDuration(LivingEntity entity) {
        throw Unsupported.method("ItemStack#getMaxItemUseDuration(LivingEntity)");
    }

    @Override
    public io.papermc.paper.inventory.ItemRarity getRarity() {
        throw Unsupported.method("ItemStack#getRarity()");
    }

    @Override
    public boolean isRepairableBy(ItemStack repairMaterial) {
        throw Unsupported.method("ItemStack#isRepairableBy(ItemStack)");
    }

    @Override
    public boolean canRepair(ItemStack toBeRepaired) {
        throw Unsupported.method("ItemStack#canRepair(ItemStack)");
    }

    @Override
    public ItemStack damage(int amount, LivingEntity livingEntity) {
        throw Unsupported.method("ItemStack#damage(int, LivingEntity)");
    }

    @Override
    public List<Component> computeTooltipLines(
            io.papermc.paper.inventory.tooltip.TooltipContext context, Player player) {
        throw Unsupported.method("ItemStack#computeTooltipLines(TooltipContext, Player)");
    }

    @Override
    public io.papermc.paper.persistence.PersistentDataContainerView getPersistentDataContainer() {
        return new ErisDataContainerView(
                new ErisDataContainerView.Store() {
                    @Override
                    public Map<String, Object> load() {
                        return ErisItemMeta.bukkitValues(snapshot());
                    }

                    @Override
                    public void save(Map<String, Object> values) {
                        throw new UnsupportedOperationException("This view is read-only");
                    }
                });
    }

    /** The bridge info of the stack's item, if registered. */
    Optional<ItemTypeInfo> typeInfo() {
        return items().info(cell.typeKey());
    }
}
