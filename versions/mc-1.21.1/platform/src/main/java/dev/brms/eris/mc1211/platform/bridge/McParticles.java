// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ParticleBurst;
import dev.brms.eris.bridge.ParticleData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SculkChargeParticleOptions;
import net.minecraft.core.particles.ShriekParticleOption;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.particles.VibrationParticleOption;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.BlockPositionSource;
import net.minecraft.world.level.gameevent.EntityPositionSource;
import org.joml.Vector3f;

/** A {@link ParticleBurst} as the game's options (ADR-066), with Paper's conversions. */
final class McParticles {

    private McParticles() {}

    /**
     * @return the options, or {@code null} when the target entity of a vibration is gone, so there
     *     is nothing to send
     * @throws IllegalArgumentException when no particle type has the key or the data is not of its
     *     form
     */
    static ParticleOptions options(ErisGameBridge bridge, ParticleBurst burst) {
        ResourceLocation id = ResourceLocation.tryParse(burst.particleKey());
        ParticleType<?> type =
                id == null ? null : BuiltInRegistries.PARTICLE_TYPE.getOptional(id).orElse(null);
        if (type == null) {
            throw new IllegalArgumentException("Unknown particle " + burst.particleKey());
        }
        ParticleData data = burst.data();
        if (data instanceof ParticleData.None) {
            if (type instanceof SimpleParticleType simple) {
                return simple;
            }
        } else if (data instanceof ParticleData.Dust dust) {
            if (type == ParticleTypes.DUST) {
                return new DustParticleOptions(rgb(dust.rgb()), dust.size());
            }
        } else if (data instanceof ParticleData.DustTransition dust) {
            if (type == ParticleTypes.DUST_COLOR_TRANSITION) {
                return new DustColorTransitionOptions(
                        rgb(dust.fromRgb()), rgb(dust.toRgb()), dust.size());
            }
        } else if (data instanceof ParticleData.Block block) {
            if (type == ParticleTypes.BLOCK
                    || type == ParticleTypes.BLOCK_MARKER
                    || type == ParticleTypes.FALLING_DUST
                    || type == ParticleTypes.DUST_PILLAR) {
                BlockState state =
                        bridge.mcBlocks()
                                .state(block.state())
                                .orElseThrow(() ->
                                        new IllegalArgumentException(
                                                "Unknown block state " + block.state()));
                return new BlockParticleOption(blockType(type), state);
            }
        } else if (data instanceof ParticleData.Item item) {
            if (type == ParticleTypes.ITEM) {
                return new ItemParticleOption(
                        ParticleTypes.ITEM, bridge.itemCodec().toStack(item.stack()));
            }
        } else if (data instanceof ParticleData.Tint tint) {
            if (type == ParticleTypes.ENTITY_EFFECT) {
                return ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, tint.argb());
            }
        } else if (data instanceof ParticleData.Roll roll) {
            if (type == ParticleTypes.SCULK_CHARGE) {
                return new SculkChargeParticleOptions(roll.radians());
            }
        } else if (data instanceof ParticleData.Delay delay) {
            if (type == ParticleTypes.SHRIEK) {
                return new ShriekParticleOption(delay.ticks());
            }
        } else if (data instanceof ParticleData.VibrationToBlock vibration) {
            if (type == ParticleTypes.VIBRATION) {
                var at = vibration.target();
                return new VibrationParticleOption(
                        new BlockPositionSource(new BlockPos(at.x(), at.y(), at.z())),
                        vibration.arrivalTicks());
            }
        } else if (data instanceof ParticleData.VibrationToEntity vibration) {
            if (type == ParticleTypes.VIBRATION) {
                Entity target =
                        vibration.target() instanceof McEntity wrapper ? wrapper.live() : null;
                return target == null
                        ? null
                        : new VibrationParticleOption(
                                new EntityPositionSource(target, target.getEyeHeight()),
                                vibration.arrivalTicks());
            }
        }
        throw new IllegalArgumentException(
                burst.particleKey()
                        + " does not take "
                        + data.getClass().getSimpleName()
                        + " data");
    }

    @SuppressWarnings("unchecked") // only the four types with block options reach this
    private static ParticleType<BlockParticleOption> blockType(ParticleType<?> type) {
        return (ParticleType<BlockParticleOption>) type;
    }

    private static Vector3f rgb(int rgb) {
        return new Vector3f(
                ((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f);
    }
}
