// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bukkit.FireworkEffect;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.FireworkMeta;

/** Meta of a firework rocket ({@code fireworks}: flight duration and explosions). */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisFireworkMeta extends ErisItemMeta implements FireworkMeta {

    static final String FIREWORKS = "minecraft:fireworks";

    ErisFireworkMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    private List<Object> explosions() {
        return compound(FIREWORKS).get("explosions") instanceof List<?> l
                ? new ArrayList<>((List<Object>) l)
                : new ArrayList<>();
    }

    private void putExplosions(List<Object> explosions) {
        Map<String, Object> root = compound(FIREWORKS);
        if (explosions.isEmpty()) {
            root.remove("explosions");
        } else {
            root.put("explosions", explosions);
        }
        putRoot(root);
    }

    private void putRoot(Map<String, Object> root) {
        if (root.isEmpty()) {
            clear(FIREWORKS);
        } else {
            put(FIREWORKS, root);
        }
    }

    @Override
    public void addEffect(FireworkEffect effect) {
        if (effect == null) {
            throw new IllegalArgumentException("Effect cannot be null");
        }
        List<Object> explosions = explosions();
        explosions.add(FireworkData.write(effect));
        putExplosions(explosions);
    }

    @Override
    public void addEffects(FireworkEffect... effects) {
        ErisDataContainerView.require(effects, "effects");
        for (FireworkEffect effect : effects) {
            addEffect(effect);
        }
    }

    @Override
    public void addEffects(Iterable<FireworkEffect> effects) {
        ErisDataContainerView.require(effects, "effects");
        effects.forEach(this::addEffect);
    }

    /** The indexes of the stored explosions Bukkit can express, in order. */
    private static List<Integer> readable(List<Object> explosions) {
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < explosions.size(); i++) {
            if (FireworkData.read(explosions.get(i)) != null) {
                result.add(i);
            }
        }
        return result;
    }

    @Override
    public List<FireworkEffect> getEffects() {
        List<Object> explosions = explosions();
        return readable(explosions).stream()
                .map(i -> FireworkData.read(explosions.get(i)))
                .toList();
    }

    @Override
    public int getEffectsSize() {
        return readable(explosions()).size();
    }

    @Override
    public void removeEffect(int index) {
        List<Object> explosions = explosions();
        int stored = readable(explosions).get(index);
        explosions.remove(stored);
        putExplosions(explosions);
    }

    @Override
    public void clearEffects() {
        putExplosions(new ArrayList<>());
    }

    @Override
    public boolean hasEffects() {
        return getEffectsSize() > 0;
    }

    @Override
    public boolean hasPower() {
        return tree(FIREWORKS) != null;
    }

    @Override
    public int getPower() {
        return compound(FIREWORKS).get("flight_duration") instanceof Number n
                ? n.intValue() & 0xFF
                : 0;
    }

    @Override
    public void setPower(int power) {
        if (power < 0 || power > 255) {
            throw new IllegalArgumentException("Power must be in the range 0 to 255: " + power);
        }
        Map<String, Object> root = compound(FIREWORKS);
        root.put("flight_duration", (byte) power);
        putRoot(root);
    }

    @Override
    public ErisFireworkMeta clone() {
        return (ErisFireworkMeta) super.clone();
    }
}
