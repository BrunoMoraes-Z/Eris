// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.brms.eris.bridge.ItemSnapshot;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/**
 * Converts between game stacks and {@link ItemSnapshot} (ADR-020). The lossless rule lives here:
 * components are encoded with their own codecs under a registry-aware NBT context, and a stack that
 * comes back is rebuilt from the snapshot's origin copy so everything the plugin did not touch is
 * kept exactly, including components with no codec.
 *
 * <p>{@link #toStack}, {@link #toStackOnto} and {@link #snapshot} may run on any thread (ADR-009
 * Amendment B): they read only frozen registries ({@code BuiltInRegistries} and the running
 * server's registry access) and keep no mutable shared state; every field is final and each call
 * builds its own maps and patch builder. The remaining members are main-thread, as is the rest of
 * the item bridge.
 */
final class ItemCodec {

    private final MinecraftServer server;

    ItemCodec(MinecraftServer server) {
        this.server = server;
    }

    RegistryOps<Tag> ops() {
        return server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
    }

    /** SNBT of a codec value, or {@code null} when the type has no codec or the value fails. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private String encode(DataComponentType<?> type, Object value) {
        // The custom data is free-form NBT: its codec turns lists of numbers into typed arrays,
        // which changes what a persistent data container holds (ADR-048). It is written as it is.
        if (value instanceof CustomData data && type == DataComponents.CUSTOM_DATA) {
            return data.copyTag().toString();
        }
        Codec codec = type.codec();
        if (codec == null) {
            return null;
        }
        DataResult<Tag> result = codec.encodeStart(ops(), value);
        return result.result().map(Tag::toString).orElse(null);
    }

    /** Parses one component value; the value may be any tag, so it is wrapped in a compound. */
    private Object decode(DataComponentType<?> type, String snbt) {
        try {
            Tag tag = WireSnbt.parse(snbt);
            if (type == DataComponents.CUSTOM_DATA && tag instanceof CompoundTag compound) {
                return CustomData.of(compound);
            }
            return type.codecOrThrow()
                    .parse(ops(), tag)
                    .getOrThrow(message ->
                            new IllegalArgumentException(
                                    "Invalid component "
                                            + BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type)
                                            + ": "
                                            + message));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalArgumentException("Invalid SNBT for component: " + snbt, e);
        }
    }

    ItemSnapshot snapshot(ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        }
        Map<String, String> set = new HashMap<>();
        Set<String> removed = new HashSet<>();
        for (Map.Entry<DataComponentType<?>, Optional<?>> entry :
                stack.getComponentsPatch().entrySet()) {
            DataComponentType<?> type = entry.getKey();
            ResourceLocation key = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
            if (key == null) {
                continue;
            }
            if (entry.getValue().isEmpty()) {
                removed.add(key.toString());
            } else {
                String snbt = encode(type, entry.getValue().get());
                if (snbt != null) {
                    set.put(key.toString(), snbt);
                }
            }
        }
        return new ItemSnapshot(
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                stack.getCount(),
                set,
                removed,
                new dev.brms.eris.bridge.OpaqueOrigin(stack.copy()));
    }

    /**
     * The stack to write onto a live stack: a snapshot without an origin starts from the live
     * stack, so a component with no codec that the snapshot never described is not erased
     * (ADR-020).
     */
    ItemStack toStackOnto(ItemSnapshot snapshot, ItemStack live) {
        if (snapshot.origin() == null && !live.isEmpty()) {
            snapshot =
                    new ItemSnapshot(
                            snapshot.typeKey(),
                            snapshot.count(),
                            snapshot.set(),
                            snapshot.removed(),
                            new dev.brms.eris.bridge.OpaqueOrigin(live.copy()));
        }
        return toStack(snapshot);
    }

    /**
     * Makes {@code target} equal to {@code desired}, a stack of the same item, without replacing
     * the object. A count of 0 changes the count only: the object keeps its components.
     */
    static void writeInPlace(ItemStack target, ItemStack desired) {
        // The count first: an empty stack answers no component map.
        target.setCount(desired.getCount());
        if (!target.isEmpty()) {
            ((PatchedDataComponentMap) target.getComponents())
                    .restorePatch(desired.getComponentsPatch());
        }
    }

    ItemStack toStack(ItemSnapshot snapshot) {
        if (snapshot == null || snapshot.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ResourceLocation id = ResourceLocation.parse(snapshot.typeKey());
        Item item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (item == null || item == Items.AIR) {
            throw new IllegalArgumentException("Unknown item " + snapshot.typeKey());
        }
        DataComponentPatch.Builder patch = DataComponentPatch.builder();
        Set<String> handled = new HashSet<>();
        if (snapshot.origin() != null
                && snapshot.origin().nativeHandle() instanceof ItemStack origin
                && !origin.isEmpty()
                && origin.getItem() == item) {
            // Start from what the stack had: keep a component the snapshot still describes
            // exactly as it was (no decode, no re-encode of the value) and every component the
            // binding could not read.
            for (Map.Entry<DataComponentType<?>, Optional<?>> entry :
                    origin.getComponentsPatch().entrySet()) {
                DataComponentType<?> type = entry.getKey();
                String key = String.valueOf(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type));
                if (entry.getValue().isEmpty()) {
                    if (snapshot.removed().contains(key)) {
                        patch.remove(type);
                        handled.add(key);
                    } else if (!snapshot.set().containsKey(key)) {
                        // The plugin put the default back: leave the patch entry out.
                        handled.add(key);
                    }
                    continue;
                }
                String before = encode(type, entry.getValue().get());
                if (before == null) {
                    setRaw(patch, type, entry.getValue().get());
                    handled.add(key);
                } else if (before.equals(snapshot.set().get(key))) {
                    setRaw(patch, type, entry.getValue().get());
                    handled.add(key);
                }
            }
        }
        for (Map.Entry<String, String> entry : snapshot.set().entrySet()) {
            if (handled.contains(entry.getKey())) {
                continue;
            }
            DataComponentType<?> type = componentType(entry.getKey());
            setRaw(patch, type, decode(type, entry.getValue()));
            handled.add(entry.getKey());
        }
        for (String key : snapshot.removed()) {
            if (handled.add(key)) {
                patch.remove(componentType(key));
            }
        }
        return new ItemStack(Holder.direct(item), snapshot.count(), patch.build());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void setRaw(
            DataComponentPatch.Builder builder, DataComponentType type, Object value) {
        builder.set(type, value);
    }

    private static DataComponentType<?> componentType(String key) {
        return BuiltInRegistries.DATA_COMPONENT_TYPE
                .getOptional(ResourceLocation.parse(key))
                .orElseThrow(() -> new IllegalArgumentException("Unknown component " + key));
    }
}
