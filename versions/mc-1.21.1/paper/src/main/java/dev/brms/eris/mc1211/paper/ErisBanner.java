// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedBanner;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.DyeColor;
import org.bukkit.block.banner.Pattern;

/**
 * A banner state over the tags of the block entity ({@link EntityData}). The base colour is that of
 * the block; setting it changes only the state, as on Paper, and matters for a shield's item data.
 * Patterns a data pack defines inline are not listed and, unlike on Paper, are kept.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisBanner extends UnsupportedBanner {

    private static final String PATTERNS = "patterns";
    private static final String NAME = "CustomName";

    private DyeColor base;

    ErisBanner(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
        this.base = colorOf(data.blockKey());
        // As Paper, update writes the patterns of the state, none included.
        if (!pluginData.isLive() && pluginData.entity().isFound()) {
            pluginData.entity().edit(tags -> tags.putIfAbsent(PATTERNS, new ArrayList<>()));
        }
    }

    /** The colour of a banner block key, {@code minecraft:red_wall_banner}. */
    static DyeColor colorOf(String blockKey) {
        String name = blockKey.substring(blockKey.indexOf(':') + 1);
        for (DyeColor color : DyeColor.values()) {
            String prefix = color.name().toLowerCase(java.util.Locale.ROOT) + "_";
            if (name.equals(prefix + "banner") || name.equals(prefix + "wall_banner")) {
                return color;
            }
        }
        return DyeColor.WHITE;
    }

    void baseColorFrom(DyeColor color) {
        this.base = color;
    }

    private Map<String, Object> view() {
        return stateData().entity().view();
    }

    private void edit(Consumer<Map<String, Object>> change) {
        stateData().entity().edit(change);
    }

    @Override
    public DyeColor getBaseColor() {
        return base;
    }

    @Override
    public void setBaseColor(DyeColor color) {
        if (color == null) {
            throw new IllegalArgumentException("color");
        }
        this.base = color;
    }

    @Override
    public List<Pattern> getPatterns() {
        return ErisBannerMeta.readAll(EntityData.list(view().get(PATTERNS)));
    }

    @Override
    @SuppressWarnings("rawtypes")
    public void setPatterns(List patterns) { // erased, as the generated stub
        List<Object> raw = new ArrayList<>();
        for (Object pattern : patterns) {
            raw.add(ErisBannerMeta.write((Pattern) pattern));
        }
        edit(tags -> tags.put(PATTERNS, raw));
    }

    private void change(Consumer<List<Object>> change) {
        edit(tags -> {
            List<Object> raw = EntityData.list(tags.get(PATTERNS));
            change.accept(raw);
            tags.put(PATTERNS, raw);
        });
    }

    @Override
    public void addPattern(Pattern pattern) {
        Object raw = ErisBannerMeta.write(pattern);
        change(list -> list.add(raw));
    }

    @Override
    public Pattern getPattern(int index) {
        return getPatterns().get(index);
    }

    @Override
    public Pattern removePattern(int index) {
        Pattern removed = getPattern(index);
        change(list -> list.remove(ErisBannerMeta.rawIndex(list, index)));
        return removed;
    }

    @Override
    public void setPattern(int index, Pattern pattern) {
        Object raw = ErisBannerMeta.write(pattern);
        change(list -> list.set(ErisBannerMeta.rawIndex(list, index), raw));
    }

    @Override
    public int numberOfPatterns() {
        return getPatterns().size();
    }

    @Override
    public Component customName() {
        return view().get(NAME) instanceof String json
                ? GsonComponentSerializer.gson().deserialize(json)
                : null;
    }

    /** As Paper, {@code update} cannot take a name away: the block keeps the one it has. */
    @Override
    public void customName(Component name) {
        edit(tags -> {
            if (name == null) {
                tags.remove(NAME);
            } else {
                tags.put(NAME, GsonComponentSerializer.gson().serialize(name));
            }
        });
    }

    @Override
    public String getCustomName() {
        Component name = customName();
        return name == null ? null : LegacyComponentSerializer.legacySection().serialize(name);
    }

    @Override
    public void setCustomName(String name) {
        customName(
                name == null ? null : LegacyComponentSerializer.legacySection().deserialize(name));
    }
}
