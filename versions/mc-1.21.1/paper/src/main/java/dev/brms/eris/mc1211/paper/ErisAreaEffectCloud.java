// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.AreaEffectCloudBridge;
import dev.brms.eris.bridge.CloudPotion;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedAreaEffectCloud;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Color;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.potion.PotionData;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.projectiles.ProjectileSource;

/**
 * An {@code AreaEffectCloud} (ADR-065), also the one a lingering potion is about to leave. The
 * particle throws: the bridge has no particle data for it. {@code getColor} answers a colour that
 * was set, else the game's colour for no effects; the game's mix of effect colours is not computed.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public final class ErisAreaEffectCloud extends UnsupportedAreaEffectCloud {

    /** {@code PotionContents#getColor} of a potion without visible effects (build 133). */
    private static final int PLAIN_COLOR = 0x385DC6;

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisAreaEffectCloud(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    private AreaEffectCloudBridge cloud() {
        return bridge.areaEffectCloud()
                .orElseThrow(() -> new IllegalStateException("not an area effect cloud"));
    }

    private void write(String call, Consumer<AreaEffectCloudBridge> change) {
        AsyncGuard.run(server, call, () -> change.accept(cloud()));
    }

    @Override
    public float getRadius() {
        return cloud().radius();
    }

    @Override
    public void setRadius(float radius) {
        write("AreaEffectCloud#setRadius", c -> c.setRadius(radius));
    }

    @Override
    public float getRadiusOnUse() {
        return cloud().radiusOnUse();
    }

    @Override
    public void setRadiusOnUse(float radius) {
        write("AreaEffectCloud#setRadiusOnUse", c -> c.setRadiusOnUse(radius));
    }

    @Override
    public float getRadiusPerTick() {
        return cloud().radiusPerTick();
    }

    @Override
    public void setRadiusPerTick(float radius) {
        write("AreaEffectCloud#setRadiusPerTick", c -> c.setRadiusPerTick(radius));
    }

    @Override
    public int getDuration() {
        return cloud().duration();
    }

    @Override
    public void setDuration(int duration) {
        write("AreaEffectCloud#setDuration", c -> c.setDuration(duration));
    }

    @Override
    public int getDurationOnUse() {
        return cloud().durationOnUse();
    }

    @Override
    public void setDurationOnUse(int duration) {
        write("AreaEffectCloud#setDurationOnUse", c -> c.setDurationOnUse(duration));
    }

    @Override
    public int getWaitTime() {
        return cloud().waitTime();
    }

    @Override
    public void setWaitTime(int ticks) {
        write("AreaEffectCloud#setWaitTime", c -> c.setWaitTime(ticks));
    }

    @Override
    public int getReapplicationDelay() {
        return cloud().reapplicationDelay();
    }

    @Override
    public void setReapplicationDelay(int delay) {
        write("AreaEffectCloud#setReapplicationDelay", c -> c.setReapplicationDelay(delay));
    }

    // --- the potion ----------------------------------------------------------------------------

    private void potion(Optional<String> key, OptionalInt color, List<EffectInfo> effects) {
        CloudPotion potion = new CloudPotion(key, color, effects);
        write("AreaEffectCloud#setPotion", c -> c.setPotion(potion));
    }

    @Override
    public PotionType getBasePotionType() {
        return cloud().potion().potionKey().map(ErisPotionMeta::typeOf).orElse(null);
    }

    @Override
    public void setBasePotionType(PotionType type) {
        CloudPotion now = cloud().potion();
        potion(
                Optional.ofNullable(type).map(t -> t.getKey().asString()),
                now.color(),
                now.customEffects());
    }

    @Override
    public PotionData getBasePotionData() {
        return ErisPotionMeta.dataOf(getBasePotionType());
    }

    @Override
    public void setBasePotionData(PotionData data) {
        setBasePotionType(data == null ? null : ErisPotionMeta.typeOf(data));
    }

    @Override
    public Color getColor() {
        return Color.fromRGB(cloud().potion().color().orElse(PLAIN_COLOR) & 0xFFFFFF);
    }

    @Override
    public void setColor(Color color) {
        CloudPotion now = cloud().potion();
        potion(now.potionKey(), OptionalInt.of(color.asRGB()), now.customEffects());
    }

    @Override
    public boolean hasCustomEffects() {
        return !cloud().potion().customEffects().isEmpty();
    }

    @Override
    public List<PotionEffect> getCustomEffects() {
        return cloud().potion().customEffects().stream().map(ErisLivingEntity::effect).toList();
    }

    @Override
    public boolean hasCustomEffect(PotionEffectType type) {
        String key = type.getKey().asString();
        return cloud().potion().customEffects().stream().anyMatch(e -> e.key().equals(key));
    }

    @Override
    public boolean addCustomEffect(PotionEffect effect, boolean overwrite) {
        // Paper (CraftAreaEffectCloud): an effect of the same type is kept unless overwritten.
        if (!overwrite && hasCustomEffect(effect.getType())) {
            return false;
        }
        CloudPotion now = cloud().potion();
        List<EffectInfo> effects = without(now, effect.getType());
        effects.add(ErisLivingEntity.info(effect));
        potion(now.potionKey(), now.color(), effects);
        return true;
    }

    @Override
    public boolean removeCustomEffect(PotionEffectType type) {
        if (!hasCustomEffect(type)) {
            return false;
        }
        CloudPotion now = cloud().potion();
        potion(now.potionKey(), now.color(), without(now, type));
        return true;
    }

    @Override
    public void clearCustomEffects() {
        CloudPotion now = cloud().potion();
        potion(now.potionKey(), now.color(), List.of());
    }

    private static List<EffectInfo> without(CloudPotion potion, PotionEffectType type) {
        String key = type.getKey().asString();
        List<EffectInfo> effects = new ArrayList<>(potion.customEffects());
        effects.removeIf(e -> e.key().equals(key));
        return effects;
    }

    // --- the source ----------------------------------------------------------------------------

    @Override
    public UUID getOwnerUniqueId() {
        return cloud().sourceUuid().orElse(null);
    }

    @Override
    public void setOwnerUniqueId(UUID id) {
        write("AreaEffectCloud#setOwnerUniqueId", c -> c.setSource(id));
    }

    @Override
    public ProjectileSource getSource() {
        UUID id = getOwnerUniqueId();
        if (id == null) {
            return null;
        }
        Entity source = server.objects().entityByUuid(id);
        return source instanceof LivingEntity living ? living : null;
    }

    /** As Paper: a living entity becomes the source, anything else clears it. */
    @Override
    public void setSource(ProjectileSource source) {
        setOwnerUniqueId(source instanceof LivingEntity living ? living.getUniqueId() : null);
    }
}
