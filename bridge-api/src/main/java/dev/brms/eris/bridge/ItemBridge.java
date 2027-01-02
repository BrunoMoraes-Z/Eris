// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/**
 * Item and registry access (ADR-020). Items, blocks and enchantments are addressed by registry key,
 * so modded entries are first-class; the Bukkit {@code Material} enum covers only the vanilla ones
 * and is mapped in the binding (ADR-015, ADR-020).
 *
 * <p>Registry reads are {@link AnyThread}: the registries are frozen once the server runs and the
 * platform serves them from an immutable snapshot taken at server start, the same guarantee Paper
 * gives for {@code Registry.get}. So are the operations that only build or convert detached values
 * from those registries ({@link #newStack}, {@link #parse}, {@link #toSnbt}, {@link #fromSnbt},
 * {@link #sameItemAndComponents}, {@link #createContainer(int)}), which Paper does not guard either
 * (ADR-009 Amendment E), and the three opaque-handle copies at the end ({@link #nativeHandle},
 * {@link #snapshotOfHandle}, {@link #applyToHandle}; Amendment B). Item entities belong to the main
 * thread.
 */
public interface ItemBridge {

    /** Registry ids understood by {@link #keys(String)}. */
    String ITEMS = "minecraft:item";

    String BLOCKS = "minecraft:block";
    String ENCHANTMENTS = "minecraft:enchantment";
    String MENUS = "minecraft:menu";

    /** All keys of a registry in registration order; empty for an unknown registry. */
    @AnyThread
    List<String> keys(String registryId);

    /**
     * The keys in a tag of the item or block registry (Bukkit's {@code Tag.REGISTRY_ITEMS} and
     * {@code REGISTRY_BLOCKS}), or empty when no such tag exists. {@code registryId} is {@link
     * #ITEMS} or {@link #BLOCKS}; {@code tagKey} is for example {@code minecraft:logs}.
     */
    @AnyThread
    Optional<List<String>> tagValues(String registryId, String tagKey);

    /**
     * The ids of every tag of the item or block registry, for example {@code minecraft:logs}
     * (Bukkit's {@code Server#getTags}); empty for any other registry id. {@code registryId} is
     * {@link #ITEMS} or {@link #BLOCKS}. Read the members with {@link #tagValues}.
     *
     * <p>Any thread may call it, as on Paper. Tags change on a data pack reload, so the ids are
     * those of the moment of the call, and a later {@link #tagValues} may already see the reload.
     */
    @AnyThread
    List<String> tagKeys(String registryId);

    /** Facts about an item, or empty when no item has this key. */
    @AnyThread
    Optional<ItemTypeInfo> item(String key);

    /** An enchantment by key, or empty. */
    @AnyThread
    Optional<EnchantmentInfo> enchantment(String key);

    /**
     * The effects of a registered potion ({@code Potion#getEffects}), in the game's order, or empty
     * when no potion has this key (ADR-048 Amendment A). A potion without effects, such as {@code
     * minecraft:water}, is present with an empty list. Modded potions and effects are included, and
     * the answer is the registry's, so a mod that changes a vanilla potion shows here. Durations
     * are those of the drunk potion, not scaled for arrows or clouds.
     *
     * @param potionKey the potion's registry key, for example {@code minecraft:long_swiftness}
     */
    @AnyThread
    Optional<List<EffectInfo>> potionEffects(String potionKey);

    /** A new stack of an item with default components; empty when the key names no item. */
    @AnyThread
    Optional<ItemSnapshot> newStack(String itemKey, int count);

    /**
     * Parses an item in the command form {@code <key>[component=value,...]} (vanilla's {@code
     * /give} argument), for {@code ItemFactory#createItemStack}.
     *
     * @throws IllegalArgumentException when the text is not a valid item
     */
    @AnyThread
    ItemSnapshot parse(String text);

    /** The whole stack as one SNBT compound, {@code {id:...,count:...,components:{...}}}. */
    @AnyThread
    String toSnbt(ItemSnapshot stack);

    /**
     * Reads the output of {@link #toSnbt}. Empty when the text is not a valid stack or its item is
     * not registered.
     */
    @AnyThread
    Optional<ItemSnapshot> fromSnbt(String snbt);

    /**
     * The game's own equality of two stacks ignoring the count, the answer of vanilla's {@code
     * ItemStack.isSameItemSameComponents}. Used when the snapshots' data differs textually but may
     * still be equal in the game.
     */
    @AnyThread
    boolean sameItemAndComponents(ItemSnapshot a, ItemSnapshot b);

    /**
     * Creates a container of {@code size} slots that no block or entity owns, for {@code
     * Bukkit.createInventory}. Its menu type is chosen from the size (rows of nine), as Paper does.
     *
     * @throws IllegalArgumentException when the size is not a positive multiple of nine up to 54
     */
    @AnyThread
    InventoryBridge createContainer(int size);

    /**
     * Creates a container of a specific menu type with that type's slot count (hopper, dispenser,
     * anvil, ...), or empty when the key is not a menu type the platform can create.
     */
    @AnyThread
    Optional<InventoryBridge> createContainer(String menuTypeKey);

    /**
     * Drops a stack into a world as an item entity, as {@code Level#addFreshEntity} of an {@code
     * ItemEntity}; the entity is returned so the binding can wrap it.
     */
    @MainThread
    Optional<EntityBridge> dropItem(LocationRecord at, ItemSnapshot stack);

    /**
     * A copy of the stack an entity holds: a dropped item, or an item frame (glow item frames and
     * mod subclasses included). An empty frame gives a present, empty snapshot; the result is empty
     * only when the entity is neither kind or is gone.
     */
    @MainThread
    Optional<ItemSnapshot> entityItem(EntityBridge itemEntity);

    /**
     * A copy of the stack a thrown item stands for ({@code ThrowableItemProjectile}: an egg, a
     * snowball, a potion, mod subclasses included), empty for any other entity and when it is gone
     * (ADR-062). It is apart from {@link #entityItem} because that one's presence tells an item
     * frame from other hangings.
     */
    @MainThread
    default Optional<ItemSnapshot> thrownItem(EntityBridge projectile) {
        throw new UnsupportedOperationException("ItemBridge#thrownItem");
    }

    /**
     * Replaces the stack a dropped item holds; ignored for any other entity, item frames included
     * (writing a frame also needs Paper's sound flag, ADR-020).
     */
    @MainThread
    void setEntityItem(EntityBridge itemEntity, ItemSnapshot stack);

    /** Ticks before the item entity can be picked up; 32767 means never. */
    @MainThread
    int pickupDelay(EntityBridge itemEntity);

    /** Sets the pickup delay in ticks. */
    @MainThread
    void setPickupDelay(EntityBridge itemEntity, int ticks);

    /**
     * A fresh game stack ({@code net.minecraft.world.item.ItemStack}) for a snapshot, as an opaque
     * object. Only {@code versions/*}{@code /platform} and {@code versions/*}{@code /craftbukkit}
     * may call it (ADR-012, G3; the name is covered by the {@code nativeHandle} rule).
     *
     * <p>Any thread, as Paper's {@code CraftItemStack.asNMSCopy} (ADR-009 Amendment B): the result
     * is a new object built from an immutable snapshot, so nothing shared is touched. It never
     * throws a thread error. ProtocolLib calls it from Netty threads.
     */
    @AnyThread
    Object nativeHandle(ItemSnapshot stack);

    /**
     * The snapshot of a game stack handed over as an opaque object; same callers as above.
     *
     * <p>Any thread (ADR-009 Amendment B). When the stack lives in an inventory this is a racy
     * read, like Paper's {@code asBukkitCopy} and a mirror's getters: it may see a stack the main
     * thread is changing. The platform does not guard it.
     */
    @AnyThread
    ItemSnapshot snapshotOfHandle(Object nativeStack);

    /**
     * Writes a snapshot onto a live game stack in place, for {@code CraftItemStack.asCraftMirror}.
     *
     * <p>Any thread (ADR-009 Amendment B), because a mirror of a stack that a packet owns is
     * written from the Netty thread that handles the packet, and the platform cannot tell such a
     * stack from one in a slot. Writing a stack that a main-thread inventory also holds races, as
     * on Paper; that is the plugin's risk.
     *
     * @return {@code false} when the item type differs (a game stack cannot change its item)
     */
    @AnyThread
    boolean applyToHandle(Object nativeStack, ItemSnapshot stack);

    /** The facts of an entity type (ADR-057 track 2), or empty when the key is not registered. */
    @AnyThread
    Optional<EntityTypeInfo> entityType(String key);

    /**
     * The game's raw id of an item ({@code Item#getId}), the data of record effects; -1 when
     * unknown.
     */
    @AnyThread
    int itemRawId(String itemKey);

    // --- ADR-072 -------------------------------------------------------------------------------

    /**
     * As {@link #dropItem}, but the item is not in the world yet: {@link WorldBridge#addEntity}
     * puts it there.
     */
    @MainThread
    default Optional<EntityBridge> createItemEntity(LocationRecord at, ItemSnapshot stack) {
        return Optional.empty();
    }
}
