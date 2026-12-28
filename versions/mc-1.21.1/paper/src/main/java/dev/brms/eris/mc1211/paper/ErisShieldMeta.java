// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.block.Banner;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ShieldMeta;

/** Meta of a shield: a banner meta, a shield meta and a block state meta, as on Paper. */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisShieldMeta extends ErisBannerMeta implements BlockStateMeta, ShieldMeta {

    private static final String COLOR = "minecraft:base_color";

    ErisShieldMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    @Override
    public boolean hasBlockState() {
        return MetaKind.SHIELD.components().stream().anyMatch(data().set()::containsKey);
    }

    @Override
    public void clearBlockState() {
        // As Paper, this takes the colour and the patterns with it.
        MetaKind.SHIELD.components().forEach(this::clear);
    }

    /** A detached banner with the shield's colour and patterns. */
    @Override
    public BlockState getBlockState() {
        DyeColor color = getBaseColor();
        Material material =
                Material.valueOf((color == null ? DyeColor.WHITE : color).name() + "_BANNER");
        Map<String, Object> tags = new LinkedHashMap<>();
        tags.put(
                "patterns",
                tree(PATTERNS) instanceof List<?> list
                        ? new ArrayList<Object>(list)
                        : new ArrayList<>());
        return ErisObjects.detachedState(
                ErisBlockData.asErisData(material.createBlockData()).unspecified(),
                StateData.detached(
                        material.getKey().toString(), EntityData.detached(EntityData.BANNER, tags)),
                server());
    }

    @Override
    public void setBlockState(BlockState blockState) {
        if (blockState == null) {
            throw new IllegalArgumentException("blockState must not be null");
        }
        if (!(blockState instanceof Banner banner)) {
            throw new IllegalArgumentException("Invalid blockState for SHIELD");
        }
        setBaseColor(banner.getBaseColor());
        ErisBlockState state = (ErisBlockState) blockState;
        Object patterns = state.stateData().entity().view().get("patterns");
        if (patterns instanceof List<?> list && !list.isEmpty()) {
            put(PATTERNS, patterns);
        } else {
            clear(PATTERNS);
        }
    }

    @Override
    public DyeColor getBaseColor() {
        return tree(COLOR) instanceof String name
                ? DyeColor.valueOf(name.toUpperCase(Locale.ROOT))
                : null;
    }

    @Override
    public void setBaseColor(DyeColor color) {
        if (color == null) {
            clear(COLOR);
        } else {
            put(COLOR, color.name().toLowerCase(Locale.ROOT));
        }
    }

    @Override
    public ErisShieldMeta clone() {
        return (ErisShieldMeta) super.clone();
    }
}
