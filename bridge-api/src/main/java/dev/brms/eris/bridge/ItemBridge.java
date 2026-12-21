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
 * gives for {@code Registry.get}. Stack and container operations are main-thread only.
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

    /** Facts about an item, or empty when no item has this key. */
    @AnyThread
    Optional<ItemTypeInfo> item(String key);

    /** An enchantment by key, or empty. */
    @AnyThread
    Optional<EnchantmentInfo> enchantment(String key);

    /** A new stack of an item with default components; empty when the key names no item. */
    @MainThread
    Optional<ItemSnapshot> newStack(String itemKey, int count);

    /**
     * Parses an item in the command form {@code <key>[component=value,...]} (vanilla's {@code
     * /give} argument), for {@code ItemFactory#createItemStack}.
     *
     * @throws IllegalArgumentException when the text is not a valid item
     */
    @MainThread
    ItemSnapshot parse(String text);

    /** The whole stack as one SNBT compound, {@code {id:...,count:...,components:{...}}}. */
    @MainThread
    String toSnbt(ItemSnapshot stack);

    /**
     * Reads the output of {@link #toSnbt}. Empty when the text is not a valid stack or its item is
     * not registered.
     */
    @MainThread
    Optional<ItemSnapshot> fromSnbt(String snbt);

    /**
     * The game's own equality of two stacks ignoring the count, the answer of vanilla's {@code
     * ItemStack.isSameItemSameComponents}. Used when the snapshots' data differs textually but may
     * still be equal in the game.
     */
    @MainThread
    boolean sameItemAndComponents(ItemSnapshot a, ItemSnapshot b);

    /**
     * Creates a container of {@code size} slots that no block or entity owns, for {@code
     * Bukkit.createInventory}. Its menu type is chosen from the size (rows of nine), as Paper does.
     *
     * @throws IllegalArgumentException when the size is not a positive multiple of nine up to 54
     */
    @MainThread
    InventoryBridge createContainer(int size);

    /**
     * Creates a container of a specific menu type with that type's slot count (hopper, dispenser,
     * anvil, ...), or empty when the key is not a menu type the platform can create.
     */
    @MainThread
    Optional<InventoryBridge> createContainer(String menuTypeKey);

    /**
     * Drops a stack into a world as an item entity, as {@code Level#addFreshEntity} of an {@code
     * ItemEntity}; the entity is returned so the binding can wrap it.
     */
    @MainThread
    Optional<EntityBridge> dropItem(LocationRecord at, ItemSnapshot stack);

    /**
     * The stack an item entity holds, or empty when the entity is not an item entity or is gone.
     */
    @MainThread
    Optional<ItemSnapshot> entityItem(EntityBridge itemEntity);

    /** Replaces the stack an item entity holds; ignored when it is not an item entity. */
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
     */
    @MainThread
    Object nativeHandle(ItemSnapshot stack);

    /** The snapshot of a game stack handed over as an opaque object; same callers as above. */
    @MainThread
    ItemSnapshot snapshotOfHandle(Object nativeStack);

    /**
     * Writes a snapshot onto a live game stack in place, for {@code CraftItemStack.asCraftMirror}.
     *
     * @return {@code false} when the item type differs (a game stack cannot change its item)
     */
    @MainThread
    boolean applyToHandle(Object nativeStack, ItemSnapshot stack);

    /**
     * The game's raw id of an item ({@code Item#getId}), the data of record effects; -1 when
     * unknown.
     */
    @AnyThread
    int itemRawId(String itemKey);
}
