// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.BlockStateMeta;

/**
 * Meta of items that carry block entity data. Spawner and sign items answer a detached state
 * (ADR-048); for the other items only testing and clearing is implemented, and the data passes
 * through untouched.
 */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisBlockStateMeta extends ErisItemMeta implements BlockStateMeta {

    private static final String DATA = "minecraft:block_entity_data";

    ErisBlockStateMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    @Override
    public boolean hasBlockState() {
        return MetaKind.BLOCK_STATE.components().stream().anyMatch(data().set()::containsKey);
    }

    @Override
    public void clearBlockState() {
        MetaKind.BLOCK_STATE.components().forEach(this::clear);
    }

    /** A copy of the item's block data as a state: changing it changes the meta when set back. */
    @Override
    public BlockState getBlockState() {
        Material material = material();
        String key = material.getKey().toString();
        String type = EntityData.typeOf(key);
        if (!EntityData.SPAWNER.equals(type)
                && !EntityData.SIGN.equals(type)
                && !EntityData.HANGING_SIGN.equals(type)) {
            // The other block entities hold items or data no typed state carries (ADR-048).
            throw Unsupported.method("BlockStateMeta#getBlockState() of " + key);
        }
        Map<String, Object> tags = new LinkedHashMap<>();
        // As the block entity of a new block saves itself.
        if (EntityData.SPAWNER.equals(type)) {
            tags.putAll(ErisCreatureSpawner.defaults());
        } else {
            tags.put("front_text", ErisSign.blankSide());
            tags.put("back_text", ErisSign.blankSide());
            tags.put("is_waxed", (byte) 0);
        }
        if (tree(DATA) instanceof Map<?, ?> saved) {
            Map<String, Object> data = ErisDataContainerView.deepCopy((Map<String, Object>) saved);
            data.remove("id");
            // As the game loads it: without potentials the next entity is the only one.
            if (EntityData.SPAWNER.equals(type) && !data.containsKey("SpawnPotentials")) {
                tags.put("SpawnPotentials", potentialsOf(data.get("SpawnData")));
            }
            tags.putAll(data);
        }
        return ErisObjects.detachedState(
                ErisBlockData.asErisData(material.createBlockData()).unspecified(),
                StateData.detached(key, EntityData.detached(type, tags)),
                server());
    }

    private static List<Object> potentialsOf(Object next) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("entity", new LinkedHashMap<>());
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("data", next == null ? data : next);
        entry.put("weight", 1);
        return new ArrayList<>(List.of(entry));
    }

    @Override
    public void setBlockState(BlockState blockState) {
        if (blockState == null) {
            throw new IllegalArgumentException("blockState must not be null");
        }
        Material material = material();
        String type = EntityData.typeOf(material.getKey().toString());
        if (!(blockState instanceof ErisBlockState state)
                || state.stateData() == null
                || state.stateData().entity() == null
                || !state.stateData().entity().type().equals(type)) {
            if (!EntityData.SPAWNER.equals(type)
                    && !EntityData.SIGN.equals(type)
                    && !EntityData.HANGING_SIGN.equals(type)) {
                throw Unsupported.method("BlockStateMeta#setBlockState of " + material.getKey());
            }
            throw new IllegalArgumentException("Invalid blockState for " + material);
        }
        Map<String, Object> data =
                new LinkedHashMap<>(
                        ErisDataContainerView.deepCopy(state.stateData().entity().view()));
        // A placed state keeps its plugin data apart from the typed keys.
        Map<String, Object> plugins = state.stateData().pluginTags();
        if (plugins != null && !plugins.isEmpty()) {
            data.put("PublicBukkitValues", plugins);
        }
        data.put("id", type);
        put(DATA, data);
    }

    private Material material() {
        Material material = Material.matchMaterial(data().typeKey());
        if (material == null || !material.isBlock()) {
            throw Unsupported.method("BlockStateMeta of " + data().typeKey());
        }
        return material;
    }

    @Override
    public ErisBlockStateMeta clone() {
        return (ErisBlockStateMeta) super.clone();
    }
}
