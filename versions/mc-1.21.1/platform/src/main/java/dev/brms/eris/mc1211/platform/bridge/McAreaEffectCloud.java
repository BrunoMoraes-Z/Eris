// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.AreaEffectCloudBridge;
import dev.brms.eris.bridge.CloudPotion;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.mc1211.platform.mixin.AreaEffectCloudAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;

/** The cloud members of an entity (ADR-065), resolved on every call. */
final class McAreaEffectCloud implements AreaEffectCloudBridge {

    private final McEntity entity;

    McAreaEffectCloud(McEntity entity) {
        this.entity = entity;
    }

    private AreaEffectCloud cloud() {
        Entity live = entity.live();
        return live instanceof AreaEffectCloud cloud ? cloud : null;
    }

    private AreaEffectCloud writable() {
        entity.bridge.requireMainThread("area effect cloud write");
        return cloud();
    }

    @Override
    public float radius() {
        AreaEffectCloud cloud = cloud();
        return cloud == null ? 0 : cloud.getRadius();
    }

    @Override
    public void setRadius(float blocks) {
        AreaEffectCloud cloud = writable();
        if (cloud != null) {
            cloud.setRadius(blocks);
        }
    }

    @Override
    public float radiusOnUse() {
        AreaEffectCloud cloud = cloud();
        return cloud == null ? 0 : cloud.getRadiusOnUse();
    }

    @Override
    public void setRadiusOnUse(float blocks) {
        AreaEffectCloud cloud = writable();
        if (cloud != null) {
            cloud.setRadiusOnUse(blocks);
        }
    }

    @Override
    public float radiusPerTick() {
        AreaEffectCloud cloud = cloud();
        return cloud == null ? 0 : cloud.getRadiusPerTick();
    }

    @Override
    public void setRadiusPerTick(float blocks) {
        AreaEffectCloud cloud = writable();
        if (cloud != null) {
            cloud.setRadiusPerTick(blocks);
        }
    }

    @Override
    public int duration() {
        AreaEffectCloud cloud = cloud();
        return cloud == null ? 0 : cloud.getDuration();
    }

    @Override
    public void setDuration(int ticks) {
        AreaEffectCloud cloud = writable();
        if (cloud != null) {
            cloud.setDuration(ticks);
        }
    }

    @Override
    public int durationOnUse() {
        AreaEffectCloud cloud = cloud();
        return cloud == null ? 0 : cloud.getDurationOnUse();
    }

    @Override
    public void setDurationOnUse(int ticks) {
        AreaEffectCloud cloud = writable();
        if (cloud != null) {
            cloud.setDurationOnUse(ticks);
        }
    }

    @Override
    public int waitTime() {
        AreaEffectCloud cloud = cloud();
        return cloud == null ? 0 : cloud.getWaitTime();
    }

    @Override
    public void setWaitTime(int ticks) {
        AreaEffectCloud cloud = writable();
        if (cloud != null) {
            cloud.setWaitTime(ticks);
        }
    }

    @Override
    public int reapplicationDelay() {
        AreaEffectCloud cloud = cloud();
        return cloud == null ? 0 : ((AreaEffectCloudAccess) cloud).eris$reapplicationDelay();
    }

    @Override
    public void setReapplicationDelay(int ticks) {
        AreaEffectCloud cloud = writable();
        if (cloud != null) {
            ((AreaEffectCloudAccess) cloud).eris$setReapplicationDelay(ticks);
        }
    }

    @Override
    public CloudPotion potion() {
        AreaEffectCloud cloud = cloud();
        if (cloud == null) {
            return CloudPotion.EMPTY;
        }
        return potionOf(((AreaEffectCloudAccess) cloud).eris$potionContents());
    }

    /** The bridge form of the game's potion, also an arrow's. */
    static CloudPotion potionOf(PotionContents contents) {
        List<EffectInfo> effects = new ArrayList<>();
        for (MobEffectInstance effect : contents.customEffects()) {
            effects.add(McLivingEntity.info(effect));
        }
        return new CloudPotion(
                contents.potion().flatMap(Holder::unwrapKey).map(key -> key.location().toString()),
                contents.customColor().map(OptionalInt::of).orElseGet(OptionalInt::empty),
                effects);
    }

    @Override
    public void setPotion(CloudPotion potion) {
        AreaEffectCloud cloud = writable();
        // Built before anything changes: an unknown key changes nothing.
        PotionContents contents =
                contentsOf(
                        potion,
                        cloud == null
                                ? PotionContents.EMPTY
                                : ((AreaEffectCloudAccess) cloud).eris$potionContents());
        if (cloud != null) {
            cloud.setPotionContents(contents);
        }
    }

    /**
     * The game's form of a potion. An effect of {@code current} that the potion still has as it was
     * read is kept, not rebuilt: the bridge form has no place for its hidden effect or the cures of
     * mods.
     *
     * @throws IllegalArgumentException when the game has no such potion or effect
     */
    static PotionContents contentsOf(CloudPotion potion, PotionContents current) {
        Optional<Holder<Potion>> base = potion.potionKey().map(McAreaEffectCloud::base);
        List<MobEffectInstance> unused = own(current);
        List<MobEffectInstance> effects = new ArrayList<>();
        for (EffectInfo info : potion.customEffects()) {
            effects.add(kept(unused, info).orElseGet(() -> effect(info)));
        }
        return new PotionContents(
                base,
                potion.color().isPresent()
                        ? Optional.of(potion.color().getAsInt())
                        : Optional.empty(),
                List.copyOf(effects));
    }

    /**
     * The custom effects themselves. {@code customEffects()} answers copies, which have lost the
     * hidden effect; {@code getAllEffects()} has the instances, after those of the base potion.
     */
    private static List<MobEffectInstance> own(PotionContents contents) {
        List<MobEffectInstance> all = new ArrayList<>();
        contents.getAllEffects().forEach(all::add);
        all.subList(0, contents.potion().map(base -> base.value().getEffects().size()).orElse(0))
                .clear();
        return all;
    }

    /** Takes from {@code unused} the first effect that reads as {@code info}. */
    private static Optional<MobEffectInstance> kept(
            List<MobEffectInstance> unused, EffectInfo info) {
        for (int i = 0; i < unused.size(); i++) {
            if (McLivingEntity.info(unused.get(i)).equals(info)) {
                return Optional.of(unused.remove(i));
            }
        }
        return Optional.empty();
    }

    private static Holder<Potion> base(String key) {
        ResourceLocation id = ResourceLocation.tryParse(key);
        Optional<Holder.Reference<Potion>> found =
                id == null ? Optional.empty() : BuiltInRegistries.POTION.getHolder(id);
        return found.orElseThrow(() -> new IllegalArgumentException("No such potion: " + key));
    }

    private static MobEffectInstance effect(EffectInfo info) {
        ResourceLocation id = ResourceLocation.tryParse(info.key());
        Optional<Holder.Reference<MobEffect>> found =
                id == null ? Optional.empty() : BuiltInRegistries.MOB_EFFECT.getHolder(id);
        return new MobEffectInstance(
                found.orElseThrow(
                        () -> new IllegalArgumentException("No such effect: " + info.key())),
                info.durationTicks() < 0
                        ? MobEffectInstance.INFINITE_DURATION
                        : info.durationTicks(),
                info.amplifier(),
                info.ambient(),
                info.particles(),
                info.icon());
    }

    @Override
    public Optional<UUID> sourceUuid() {
        AreaEffectCloud cloud = cloud();
        return cloud == null
                ? Optional.empty()
                : Optional.ofNullable(((AreaEffectCloudAccess) cloud).eris$ownerUuid());
    }

    @Override
    public void setSource(UUID source) {
        AreaEffectCloud cloud = writable();
        if (cloud != null) {
            AreaEffectCloudAccess access = (AreaEffectCloudAccess) cloud;
            access.eris$setOwnerUuid(source);
            // The game looks the entity up by the UUID when it first needs it.
            access.eris$setOwner(null);
        }
    }
}
