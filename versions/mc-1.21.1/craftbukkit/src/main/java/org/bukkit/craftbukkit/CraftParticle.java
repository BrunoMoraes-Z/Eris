// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import com.google.common.base.Preconditions;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SculkChargeParticleOptions;
import net.minecraft.core.particles.ShriekParticleOption;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.particles.VibrationParticleOption;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.gameevent.BlockPositionSource;
import net.minecraft.world.level.gameevent.EntityPositionSource;
import net.minecraft.world.level.gameevent.PositionSource;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Vibration;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.inventory.ItemStack;
import org.bukkit.material.MaterialData;
import org.joml.Vector3f;

/**
 * The static conversions of Paper's particle class, which ProtocolLib's {@code WrappedParticle}
 * looks up by shape. The signatures and the data mapping are those of Paper 1.21.1 build 133
 * ({@code javap -c} on {@code CraftParticle} and {@code CraftParticle$CraftParticleRegistry$1} to
 * {@code $9}). Paper's class is also the value type of a registry; Eris has only the statics. Safe
 * on any thread: built-in registries and the caller's own objects.
 */
public final class CraftParticle {

    private CraftParticle() {}

    /** The particle of a game particle type; a type with no API particle is refused. */
    public static Particle minecraftToBukkit(ParticleType<?> minecraft) {
        Preconditions.checkArgument(minecraft != null);
        ResourceLocation key = BuiltInRegistries.PARTICLE_TYPE.getKey(minecraft);
        Particle bukkit = key == null ? null : Keys.BY_KEY.get(key.toString());
        Preconditions.checkArgument(bukkit != null);
        return bukkit;
    }

    /** The game particle type of a particle. */
    public static ParticleType<?> bukkitToMinecraft(Particle bukkit) {
        Preconditions.checkArgument(bukkit != null);
        return BuiltInRegistries.PARTICLE_TYPE
                .getOptional(ResourceLocation.parse(bukkit.getKey().toString()))
                .orElseThrow();
    }

    /** The game's particle with its data, as {@code World#spawnParticle} takes it. */
    @SuppressWarnings("unchecked")
    public static <D> ParticleOptions createParticleParam(Particle particle, D data) {
        Preconditions.checkArgument(particle != null, "particle cannot be null");
        Object value = convertLegacy(data);
        Class<?> type = particle.getDataType();
        if (type != Void.class) {
            Preconditions.checkArgument(value != null, "missing required data %s", type);
        }
        if (value != null) {
            Preconditions.checkArgument(
                    type.isInstance(value), "data (%s) should be %s", value.getClass(), type);
        }
        ParticleType<?> minecraft = bukkitToMinecraft(particle);
        if (type == Void.class) {
            return (SimpleParticleType) minecraft;
        }
        // By the particle's type, not the object's: DustTransition is a DustOptions too.
        if (type == Particle.DustTransition.class) {
            Particle.DustTransition dust = (Particle.DustTransition) value;
            return new DustColorTransitionOptions(
                    vector(dust.getColor()), vector(dust.getToColor()), dust.getSize());
        }
        if (type == Particle.DustOptions.class) {
            Particle.DustOptions dust = (Particle.DustOptions) value;
            return new DustParticleOptions(vector(dust.getColor()), dust.getSize());
        }
        if (value instanceof ItemStack stack) {
            return new ItemParticleOption(
                    (ParticleType<ItemParticleOption>) minecraft, CraftItemStack.asNMSCopy(stack));
        }
        if (value instanceof BlockData block) {
            return new BlockParticleOption(
                    (ParticleType<BlockParticleOption>) minecraft,
                    ((CraftBlockData) block).getState());
        }
        if (value instanceof Color color) {
            return ColorParticleOption.create(
                    (ParticleType<ColorParticleOption>) minecraft, color.asARGB());
        }
        if (value instanceof Float roll) {
            return new SculkChargeParticleOptions(roll);
        }
        if (value instanceof Integer delay) {
            return new ShriekParticleOption(delay);
        }
        Vibration vibration = (Vibration) value;
        return new VibrationParticleOption(
                destination(vibration.getDestination()), vibration.getArrivalTime());
    }

    /** The old {@code MaterialData} of a block particle as block data; anything else unchanged. */
    @SuppressWarnings({"unchecked", "deprecation", "removal"}) // old plugins pass MaterialData
    public static <T> T convertLegacy(T object) {
        if (object instanceof MaterialData legacy) {
            return (T) org.bukkit.Bukkit.getUnsafe().fromLegacy(legacy).createBlockData();
        }
        return object;
    }

    private static Vector3f vector(Color color) {
        return new Vector3f(
                color.getRed() / 255.0f, color.getGreen() / 255.0f, color.getBlue() / 255.0f);
    }

    private static PositionSource destination(Vibration.Destination destination) {
        if (destination instanceof Vibration.Destination.BlockDestination block) {
            Location at = block.getLocation();
            return new BlockPositionSource(
                    new BlockPos(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
        }
        if (destination instanceof Vibration.Destination.EntityDestination to) {
            net.minecraft.world.entity.Entity entity = ((CraftEntity) to.getEntity()).getHandle();
            return new EntityPositionSource(entity, entity.getEyeHeight());
        }
        throw new IllegalArgumentException("Unknown vibration destination " + destination);
    }

    /** The particles by key, without {@code org.bukkit.Registry}, which needs a running server. */
    private static final class Keys {

        static final Map<String, Particle> BY_KEY = index();

        private static Map<String, Particle> index() {
            Map<String, Particle> index = new HashMap<>();
            for (Particle particle : Particle.values()) {
                index.put(particle.getKey().toString(), particle);
            }
            return index;
        }
    }
}
