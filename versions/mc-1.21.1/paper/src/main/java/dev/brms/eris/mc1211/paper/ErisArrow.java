// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CloudPotion;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedArrow;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.UnaryOperator;
import org.bukkit.Color;
import org.bukkit.potion.PotionData;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

/**
 * A {@code Arrow}, so that the {@code instanceof} checks of plugins hold on the projectile events,
 * with its potion, which protection plugins read when an arrow hurts. Its item, pickup and damage
 * throw until the bridge carries them; some other reads answer ({@code NeutralReads}).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public final class ErisArrow extends UnsupportedArrow {

    public ErisArrow(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    // --- the potion, as CraftArrow (Paper build 133) -------------------------------------------

    private final ErisServer server;
    private final EntityBridge bridge;

    private CloudPotion potion() {
        return bridge.arrowPotion().orElse(CloudPotion.EMPTY);
    }

    private void write(String call, UnaryOperator<CloudPotion> change) {
        AsyncGuard.run(server, call, () -> bridge.setArrowPotion(change.apply(potion())));
    }

    @Override
    public PotionType getBasePotionType() {
        return potion().potionKey().map(ErisPotionMeta::typeOf).orElse(null);
    }

    @Override
    public void setBasePotionType(PotionType type) {
        write(
                "Arrow#setBasePotionType",
                now ->
                        new CloudPotion(
                                Optional.ofNullable(type).map(t -> t.getKey().asString()),
                                now.color(),
                                now.customEffects()));
    }

    @Override
    public PotionData getBasePotionData() {
        return ErisPotionMeta.dataOf(getBasePotionType());
    }

    @Override
    public void setBasePotionData(PotionData data) {
        setBasePotionType(data == null ? null : ErisPotionMeta.typeOf(data));
    }

    /** {@code null} when the arrow has no colour, as Paper. */
    @Override
    public Color getColor() {
        int color = bridge.arrowColor();
        return color == -1 ? null : Color.fromARGB(color);
    }

    /** As Paper, {@code null} is stored as the colour -1. */
    @Override
    public void setColor(Color color) {
        int argb = color == null ? -1 : color.asARGB();
        write(
                "Arrow#setColor",
                now -> new CloudPotion(now.potionKey(), OptionalInt.of(argb), now.customEffects()));
    }

    @Override
    public boolean hasCustomEffects() {
        return !potion().customEffects().isEmpty();
    }

    @Override
    public List<PotionEffect> getCustomEffects() {
        return potion().customEffects().stream().map(ErisLivingEntity::effect).toList();
    }

    @Override
    public boolean hasCustomEffect(PotionEffectType type) {
        String key = type.getKey().asString();
        return potion().customEffects().stream().anyMatch(e -> e.key().equals(key));
    }

    @Override
    public boolean addCustomEffect(PotionEffect effect, boolean overwrite) {
        if (!overwrite && hasCustomEffect(effect.getType())) {
            return false;
        }
        write(
                "Arrow#addCustomEffect",
                now -> {
                    List<EffectInfo> effects = without(now, effect.getType());
                    effects.add(ErisLivingEntity.info(effect));
                    return new CloudPotion(now.potionKey(), now.color(), effects);
                });
        return true;
    }

    @Override
    public boolean removeCustomEffect(PotionEffectType type) {
        if (!hasCustomEffect(type)) {
            return false;
        }
        write(
                "Arrow#removeCustomEffect",
                now -> new CloudPotion(now.potionKey(), now.color(), without(now, type)));
        return true;
    }

    @Override
    public void clearCustomEffects() {
        write(
                "Arrow#clearCustomEffects",
                now -> new CloudPotion(now.potionKey(), now.color(), List.of()));
    }

    private static List<EffectInfo> without(CloudPotion potion, PotionEffectType type) {
        String key = type.getKey().asString();
        List<EffectInfo> effects = new ArrayList<>(potion.customEffects());
        effects.removeIf(e -> e.key().equals(key));
        return effects;
    }
}
