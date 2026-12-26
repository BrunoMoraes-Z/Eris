// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.brms.eris.mc1211.platform.mixin.ThrowableItemProjectileAccess;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.EnchantmentInfo;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityTypeInfo;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemTypeInfo;
import dev.brms.eris.bridge.LocationRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;

/**
 * Items and registries behind the bridge (ADR-020). Registry reads work from any thread: the
 * registries are frozen once the server runs. The three opaque-handle copies ({@code nativeHandle},
 * {@code snapshotOfHandle}, {@code applyToHandle}) are any-thread (ADR-009 Amendment B); every
 * other stack operation is main-thread only.
 */
final class McItems implements ItemBridge {
    @Override
    public Optional<EntityTypeInfo> entityType(String key) {
        ResourceLocation location = id(key);
        if (location == null) {
            return Optional.empty();
        }
        // getOptional, not get: the registry answers the pig for an unknown key.
        return BuiltInRegistries.ENTITY_TYPE
                .getOptional(location)
                .map(type ->
                        new EntityTypeInfo(
                                location.toString(),
                                DefaultAttributes.hasSupplier(type),
                                type.canSummon()));
    }

    @Override
    public int itemRawId(String itemKey) {
        ResourceLocation location = id(itemKey);
        if (location == null || !BuiltInRegistries.ITEM.containsKey(location)) {
            return -1;
        }
        return BuiltInRegistries.ITEM.getId(BuiltInRegistries.ITEM.get(location));
    }

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final ItemCodec codec;

    McItems(ErisGameBridge bridge, ItemCodec codec) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.codec = codec;
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.tryParse(key);
    }

    @Override
    public List<String> keys(String registryId) {
        List<String> keys = new ArrayList<>();
        switch (registryId) {
            case ITEMS -> BuiltInRegistries.ITEM.keySet().forEach(k -> keys.add(k.toString()));
            case BLOCKS -> BuiltInRegistries.BLOCK.keySet().forEach(k -> keys.add(k.toString()));
            case MENUS -> BuiltInRegistries.MENU.keySet().forEach(k -> keys.add(k.toString()));
            case ENCHANTMENTS ->
                    server.registryAccess()
                            .registryOrThrow(Registries.ENCHANTMENT)
                            .keySet()
                            .forEach(k -> keys.add(k.toString()));
            default -> {
                // Any other registry by id: built-in registries, then the data-driven ones of the
                // running server (damage types, banner patterns, trim materials, ...).
                ResourceLocation id = id(registryId);
                if (id != null) {
                    BuiltInRegistries.REGISTRY
                            .getOptional(id)
                            .ifPresentOrElse(
                                    registry ->
                                            registry.keySet().forEach(k -> keys.add(k.toString())),
                                    () ->
                                            server.registryAccess()
                                                    .registries()
                                                    .filter(e -> e.key().location().equals(id))
                                                    .findFirst()
                                                    .ifPresent(e ->
                                                            e.value()
                                                                    .keySet()
                                                                    .forEach(k ->
                                                                            keys.add(
                                                                                    k
                                                                                            .toString()))));
                }
            }
        }
        return keys;
    }

    @Override
    public Optional<List<String>> tagValues(String registryId, String tagKey) {
        ResourceLocation tag = id(tagKey);
        if (tag == null) {
            return Optional.empty();
        }
        List<String> keys = new ArrayList<>();
        if (ITEMS.equals(registryId)) {
            return BuiltInRegistries.ITEM
                    .getTag(net.minecraft.tags.TagKey.create(Registries.ITEM, tag))
                    .map(set -> {
                        set.forEach(holder ->
                                holder.unwrapKey()
                                        .ifPresent(k -> keys.add(k.location().toString())));
                        return keys;
                    });
        }
        if (BLOCKS.equals(registryId)) {
            return BuiltInRegistries.BLOCK
                    .getTag(net.minecraft.tags.TagKey.create(Registries.BLOCK, tag))
                    .map(set -> {
                        set.forEach(holder ->
                                holder.unwrapKey()
                                        .ifPresent(k -> keys.add(k.location().toString())));
                        return keys;
                    });
        }
        return Optional.empty();
    }

    @Override
    public List<String> tagKeys(String registryId) {
        net.minecraft.core.Registry<?> registry =
                ITEMS.equals(registryId)
                        ? BuiltInRegistries.ITEM
                        : BLOCKS.equals(registryId) ? BuiltInRegistries.BLOCK : null;
        return registry == null
                ? List.of()
                : registry.getTagNames().map(tag -> tag.location().toString()).toList();
    }

    @Override
    public Optional<ItemTypeInfo> item(String key) {
        ResourceLocation id = id(key);
        if (id == null) {
            return Optional.empty();
        }
        return BuiltInRegistries.ITEM
                .getOptional(id)
                .map(item -> {
                    ItemStack sample = item.getDefaultInstance();
                    String block =
                            item instanceof BlockItem blockItem
                                    ? BuiltInRegistries.BLOCK
                                            .getKey(blockItem.getBlock())
                                            .toString()
                                    : null;
                    return new ItemTypeInfo(
                            key.indexOf(':') < 0 ? "minecraft:" + key : key,
                            sample.getMaxStackSize(),
                            sample.getMaxDamage(),
                            block,
                            item.getDescriptionId());
                });
    }

    @Override
    public Optional<EnchantmentInfo> enchantment(String key) {
        ResourceLocation id = id(key);
        if (id == null) {
            return Optional.empty();
        }
        Registry<Enchantment> registry =
                server.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        return registry.getOptional(id)
                .map(enchantment ->
                        new EnchantmentInfo(
                                id.toString(),
                                enchantment.getMaxLevel(),
                                enchantment.getMinLevel(),
                                enchantment.description().getContents()
                                                instanceof TranslatableContents translatable
                                        ? translatable.getKey()
                                        : "enchantment." + id.getNamespace() + "." + id.getPath()));
    }

    @Override
    public Optional<List<EffectInfo>> potionEffects(String potionKey) {
        ResourceLocation id = id(potionKey);
        if (id == null) {
            return Optional.empty();
        }
        return BuiltInRegistries.POTION
                .getOptional(id)
                .map(potion -> potion.getEffects().stream().map(McLivingEntity::info).toList());
    }

    @Override
    public Optional<ItemSnapshot> newStack(String itemKey, int count) {
        bridge.requireMainThread("item stack");
        ResourceLocation id = id(itemKey);
        if (id == null) {
            return Optional.empty();
        }
        return BuiltInRegistries.ITEM
                .getOptional(id)
                .filter(item -> item != Items.AIR)
                .map(item -> codec.snapshot(new ItemStack(item, count)));
    }

    @Override
    public ItemSnapshot parse(String text) {
        bridge.requireMainThread("item parse");
        try {
            ItemParser.ItemResult result =
                    new ItemParser(server.registryAccess()).parse(new StringReader(text));
            DataComponentPatch patch = result.components();
            ItemStack stack = new ItemStack(result.item(), 1, patch);
            return codec.snapshot(stack);
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    @Override
    public String toSnbt(ItemSnapshot stack) {
        bridge.requireMainThread("item serialize");
        ItemStack game = codec.toStack(stack);
        if (game.isEmpty()) {
            return "{}";
        }
        Tag tag =
                ItemStack.CODEC
                        .encodeStart(codec.ops(), game)
                        .getOrThrow(IllegalStateException::new);
        return tag.toString();
    }

    @Override
    public Optional<ItemSnapshot> fromSnbt(String snbt) {
        bridge.requireMainThread("item deserialize");
        try {
            // The same reader as components, so NaN and infinite numbers stay numbers.
            Tag tag = WireSnbt.parse(snbt);
            return ItemStack.OPTIONAL_CODEC
                    .parse(codec.ops(), tag)
                    .result()
                    .filter(stack -> !stack.isEmpty())
                    .map(codec::snapshot);
        } catch (CommandSyntaxException e) {
            return Optional.empty();
        }
    }

    @Override
    public boolean sameItemAndComponents(ItemSnapshot a, ItemSnapshot b) {
        bridge.requireMainThread("item compare");
        return ItemStack.isSameItemSameComponents(codec.toStack(a), codec.toStack(b));
    }

    @Override
    public InventoryBridge createContainer(int size) {
        bridge.requireMainThread("inventory create");
        String key = McMenus.keyForSize(size);
        if (key == null || size <= 0) {
            throw new IllegalArgumentException(
                    "Size for custom inventory must be a multiple of 9 between 9 and 54 slots (or 5): "
                            + size);
        }
        return McInventory.ofContainer(bridge, new SimpleContainer(size), key);
    }

    @Override
    public Optional<InventoryBridge> createContainer(String menuTypeKey) {
        bridge.requireMainThread("inventory create");
        int size =
                switch (menuTypeKey) {
                    case "minecraft:hopper" -> 5;
                    case "minecraft:generic_3x3" -> 9;
                    default -> {
                        if (menuTypeKey.startsWith("minecraft:generic_9x")) {
                            try {
                                yield 9
                                        * Integer.parseInt(
                                                menuTypeKey.substring(
                                                        "minecraft:generic_9x".length()));
                            } catch (NumberFormatException e) {
                                yield 0;
                            }
                        }
                        yield 0;
                    }
                };
        if (size <= 0 || size > 54) {
            return Optional.empty();
        }
        return Optional.of(McInventory.ofContainer(bridge, new SimpleContainer(size), menuTypeKey));
    }

    @Override
    public Optional<EntityBridge> dropItem(LocationRecord at, ItemSnapshot stack) {
        bridge.requireMainThread("item drop");
        ServerLevel level = bridge.levelOf(at.worldKey()).orElse(null);
        ItemStack game = codec.toStack(stack);
        if (level == null || game.isEmpty()) {
            return Optional.empty();
        }
        ItemEntity entity = new ItemEntity(level, at.x(), at.y(), at.z(), game);
        entity.setDefaultPickUpDelay();
        if (!level.addFreshEntity(entity)) {
            return Optional.empty();
        }
        return Optional.of(bridge.entity(entity));
    }

    private ItemEntity itemEntity(EntityBridge bridgeEntity) {
        Object handle = bridgeEntity.nativeHandle();
        return handle instanceof ItemEntity item ? item : null;
    }

    @Override
    public Optional<ItemSnapshot> thrownItem(EntityBridge projectile) {
        bridge.requireMainThread("thrown item");
        if (!(projectile.nativeHandle() instanceof ThrowableItemProjectile thrown)) {
            return Optional.empty();
        }
        ItemStack stack = thrown.getItem();
        return Optional.of(
                codec.snapshot(
                        stack.isEmpty()
                                ? new ItemStack(
                                        ((ThrowableItemProjectileAccess) thrown).eris$defaultItem())
                                : stack.copy()));
    }

    @Override
    public Optional<ItemSnapshot> entityItem(EntityBridge itemEntity) {
        bridge.requireMainThread("item entity item");
        Object handle = itemEntity.nativeHandle();
        if (handle instanceof ItemEntity item) {
            return Optional.of(codec.snapshot(item.getItem()));
        }
        // Glow frames and mods' frames are ItemFrames (ADR-020); an empty one answers empty stack.
        return handle instanceof ItemFrame frame
                ? Optional.of(codec.snapshot(frame.getItem()))
                : Optional.empty();
    }

    @Override
    public void setEntityItem(EntityBridge itemEntity, ItemSnapshot stack) {
        bridge.requireMainThread("item entity item");
        ItemEntity item = itemEntity(itemEntity);
        if (item != null) {
            item.setItem(codec.toStack(stack));
        }
    }

    @Override
    public int pickupDelay(EntityBridge itemEntity) {
        bridge.requireMainThread("item entity pickup delay");
        ItemEntity item = itemEntity(itemEntity);
        return item == null ? 0 : item.pickupDelay;
    }

    @Override
    public void setPickupDelay(EntityBridge itemEntity, int ticks) {
        bridge.requireMainThread("item entity pickup delay");
        ItemEntity item = itemEntity(itemEntity);
        if (item != null) {
            item.setPickUpDelay(ticks);
        }
    }

    @Override
    public Object nativeHandle(ItemSnapshot stack) {
        return codec.toStack(stack);
    }

    @Override
    public ItemSnapshot snapshotOfHandle(Object nativeStack) {
        return codec.snapshot((ItemStack) nativeStack);
    }

    @Override
    public boolean applyToHandle(Object nativeStack, ItemSnapshot stack) {
        ItemStack target = (ItemStack) nativeStack;
        ItemStack desired = codec.toStackOnto(stack, target);
        if (desired.isEmpty() || target.isEmpty() || target.getItem() != desired.getItem()) {
            return false;
        }
        ItemCodec.writeInPlace(target, desired);
        return true;
    }

    @SuppressWarnings("unused")
    private static Item unused() {
        return Items.AIR;
    }
}
