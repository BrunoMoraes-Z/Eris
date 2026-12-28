// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.DyeColor;
import org.bukkit.NamespacedKey;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.BannerMeta;

/** Meta of banners ({@code banner_patterns}). */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
class ErisBannerMeta extends ErisItemMeta implements BannerMeta {

    static final String PATTERNS = "minecraft:banner_patterns";

    ErisBannerMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    private List<Object> raw() {
        return tree(PATTERNS) instanceof List<?> l
                ? new ArrayList<>((List<Object>) l)
                : new ArrayList<>();
    }

    private void putRaw(List<Object> patterns) {
        if (patterns.isEmpty()) {
            clear(PATTERNS);
        } else {
            put(PATTERNS, patterns);
        }
    }

    static Object write(Pattern pattern) {
        ErisDataContainerView.require(pattern, "pattern");
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("color", pattern.getColor().name().toLowerCase(Locale.ROOT));
        map.put("pattern", pattern.getPattern().getKey().asString());
        return map;
    }

    /** Null for a pattern defined inline by a data pack, which has no key to report. */
    private static Pattern read(Object raw) {
        Map<String, Object> map = (Map<String, Object>) raw;
        if (!(map.get("pattern") instanceof String key)
                || !(map.get("color") instanceof String color)) {
            return null;
        }
        PatternType type =
                io.papermc.paper.registry.RegistryAccess.registryAccess()
                        .getRegistry(io.papermc.paper.registry.RegistryKey.BANNER_PATTERN)
                        .get(NamespacedKey.fromString(key));
        return type == null
                ? null
                : new Pattern(DyeColor.valueOf(color.toUpperCase(Locale.ROOT)), type);
    }

    static List<Pattern> readAll(List<Object> raw) {
        List<Pattern> result = new ArrayList<>();
        for (Object entry : raw) {
            Pattern pattern = read(entry);
            if (pattern != null) {
                result.add(pattern);
            }
        }
        return result;
    }

    @Override
    public List<Pattern> getPatterns() {
        return readAll(raw());
    }

    @Override
    public void setPatterns(List<Pattern> patterns) {
        List<Object> result = new ArrayList<>();
        patterns.forEach(p -> result.add(write(p)));
        putRaw(result);
    }

    @Override
    public void addPattern(Pattern pattern) {
        List<Object> result = raw();
        result.add(write(pattern));
        putRaw(result);
    }

    @Override
    public Pattern getPattern(int index) {
        return read(raw().get(index));
    }

    @Override
    public Pattern removePattern(int index) {
        List<Object> result = raw();
        Pattern removed = read(result.remove(index));
        putRaw(result);
        return removed;
    }

    @Override
    public void setPattern(int index, Pattern pattern) {
        List<Object> result = raw();
        result.set(index, write(pattern));
        putRaw(result);
    }

    @Override
    public int numberOfPatterns() {
        return raw().size();
    }

    @Override
    public ErisBannerMeta clone() {
        return (ErisBannerMeta) super.clone();
    }
}
