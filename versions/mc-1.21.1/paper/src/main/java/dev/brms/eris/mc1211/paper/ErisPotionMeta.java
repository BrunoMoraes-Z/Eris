// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.collect.ImmutableList;
import dev.brms.eris.bridge.ItemSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionData;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

/** Meta of potions and tipped arrows ({@code potion_contents}). */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisPotionMeta extends ErisItemMeta implements PotionMeta {

    static final String CONTENTS = "minecraft:potion_contents";

    ErisPotionMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    /** The contents as a compound; the short form (a potion key) reads as one too. */
    private Map<String, Object> contents() {
        Object tree = tree(CONTENTS);
        if (tree instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        if (tree instanceof String potion) {
            result.put("potion", potion);
        }
        return result;
    }

    private void putContents(Map<String, Object> contents) {
        if (contents.get("custom_effects") instanceof List<?> l && l.isEmpty()) {
            contents.remove("custom_effects");
        }
        if (contents.isEmpty()) {
            clear(CONTENTS);
        } else {
            put(CONTENTS, contents);
        }
    }

    private void set(String name, Object value) {
        Map<String, Object> contents = contents();
        if (value == null) {
            contents.remove(name);
        } else {
            contents.put(name, value);
        }
        putContents(contents);
    }

    @Override
    public boolean hasBasePotionType() {
        return getBasePotionType() != null;
    }

    @Override
    public PotionType getBasePotionType() {
        return contents().get("potion") instanceof String key ? typeOf(key) : null;
    }

    @Override
    public void setBasePotionType(PotionType type) {
        set("potion", type == null ? null : type.getKey().asString());
    }

    @Override
    public PotionData getBasePotionData() {
        return dataOf(getBasePotionType());
    }

    @Override
    public void setBasePotionData(PotionData data) {
        setBasePotionType(data == null ? null : typeOf(data));
    }

    /** The API's constant of a potion key, or null for a potion it has none for. */
    static PotionType typeOf(String key) {
        for (PotionType type : PotionType.values()) {
            if (type.getKey().asString().equals(key)) {
                return type;
            }
        }
        return null;
    }

    static PotionData dataOf(PotionType type) {
        if (type == null) {
            return null;
        }
        String name = type.name();
        if (name.startsWith("LONG_")) {
            return new PotionData(PotionType.valueOf(name.substring(5)), true, false);
        }
        if (name.startsWith("STRONG_")) {
            return new PotionData(PotionType.valueOf(name.substring(7)), false, true);
        }
        return new PotionData(type);
    }

    static PotionType typeOf(PotionData data) {
        String prefix = data.isExtended() ? "LONG_" : data.isUpgraded() ? "STRONG_" : "";
        return PotionType.valueOf(prefix + data.getType().name());
    }

    /**
     * The effects of the base potion and the custom ones, in the game's order ({@code
     * PotionContents#getAllEffects}). The base one is read by its key, so a mod's potion has its
     * effects too.
     */
    List<PotionEffect> allEffects() {
        ImmutableList.Builder<PotionEffect> result = ImmutableList.builder();
        if (contents().get("potion") instanceof String key) {
            server().bridge()
                    .items()
                    .potionEffects(key)
                    .orElse(List.of())
                    .forEach(info -> result.add(ErisLivingEntity.effect(info)));
        }
        return result.addAll(getCustomEffects()).build();
    }

    @Override
    public boolean hasColor() {
        return contents().containsKey("custom_color");
    }

    @Override
    public Color getColor() {
        return contents().get("custom_color") instanceof Number n
                ? Color.fromRGB(n.intValue() & 0xFFFFFF)
                : null;
    }

    @Override
    public void setColor(Color color) {
        set("custom_color", color == null ? null : color.asRGB());
    }

    // --- custom effects ----------------------------------------------------------------------

    private List<Object> rawEffects() {
        return contents().get("custom_effects") instanceof List<?> l
                ? new ArrayList<>((List<Object>) l)
                : new ArrayList<>();
    }

    private void putEffects(List<Object> effects) {
        set("custom_effects", effects);
    }

    private static String idOf(Object effect) {
        return String.valueOf(((Map<String, Object>) effect).get("id"));
    }

    private int indexOf(List<Object> effects, PotionEffectType type) {
        String id = type.getKey().asString();
        for (int i = 0; i < effects.size(); i++) {
            if (idOf(effects.get(i)).equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private static int number(Map<String, Object> map, String name, int fallback) {
        return map.get(name) instanceof Number n ? n.intValue() : fallback;
    }

    private static PotionEffect effect(Object raw) {
        Map<String, Object> map = (Map<String, Object>) raw;
        PotionEffectType type = org.bukkit.Registry.EFFECT.get(NamespacedKey.fromString(idOf(raw)));
        if (type == null) {
            return null;
        }
        boolean particles = number(map, "show_particles", 1) != 0;
        return new PotionEffect(
                type,
                number(map, "duration", 0),
                // A byte on the wire, unsigned as the game reads it.
                number(map, "amplifier", 0) & 0xFF,
                number(map, "ambient", 0) != 0,
                particles,
                number(map, "show_icon", particles ? 1 : 0) != 0);
    }

    private static Map<String, Object> raw(PotionEffect effect) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", effect.getType().getKey().asString());
        if (effect.getAmplifier() != 0) {
            map.put("amplifier", (byte) effect.getAmplifier());
        }
        if (effect.getDuration() != 0) {
            map.put("duration", effect.getDuration());
        }
        if (effect.isAmbient()) {
            map.put("ambient", (byte) 1);
        }
        if (!effect.hasParticles()) {
            map.put("show_particles", (byte) 0);
        }
        map.put("show_icon", (byte) (effect.hasIcon() ? 1 : 0));
        return map;
    }

    @Override
    public boolean hasCustomEffects() {
        return !rawEffects().isEmpty();
    }

    @Override
    public List<PotionEffect> getCustomEffects() {
        ImmutableList.Builder<PotionEffect> result = ImmutableList.builder();
        for (Object raw : rawEffects()) {
            PotionEffect effect = effect(raw);
            if (effect != null) {
                result.add(effect);
            }
        }
        return result.build();
    }

    @Override
    public boolean addCustomEffect(PotionEffect effect, boolean overwrite) {
        ErisDataContainerView.require(effect, "effect");
        List<Object> effects = rawEffects();
        int index = indexOf(effects, effect.getType());
        if (index < 0) {
            effects.add(raw(effect));
        } else {
            if (!overwrite) {
                return false;
            }
            PotionEffect old = effect(effects.get(index));
            if (old != null
                    && old.getAmplifier() == effect.getAmplifier()
                    && old.getDuration() == effect.getDuration()
                    && old.isAmbient() == effect.isAmbient()) {
                return false;
            }
            effects.set(index, raw(effect));
        }
        putEffects(effects);
        return true;
    }

    @Override
    public boolean removeCustomEffect(PotionEffectType type) {
        ErisDataContainerView.require(type, "type");
        List<Object> effects = rawEffects();
        String id = type.getKey().asString();
        boolean removed = effects.removeIf(e -> idOf(e).equals(id));
        if (removed) {
            putEffects(effects);
        }
        return removed;
    }

    @Override
    public boolean hasCustomEffect(PotionEffectType type) {
        ErisDataContainerView.require(type, "type");
        return indexOf(rawEffects(), type) >= 0;
    }

    @Override
    public boolean setMainEffect(PotionEffectType type) {
        ErisDataContainerView.require(type, "type");
        List<Object> effects = rawEffects();
        int index = indexOf(effects, type);
        if (index <= 0) {
            return false;
        }
        Object first = effects.get(0);
        effects.set(0, effects.get(index));
        effects.set(index, first);
        putEffects(effects);
        return true;
    }

    @Override
    public boolean clearCustomEffects() {
        boolean had = hasCustomEffects();
        if (had) {
            set("custom_effects", null);
        }
        return had;
    }

    @Override
    public ErisPotionMeta clone() {
        return (ErisPotionMeta) super.clone();
    }
}
