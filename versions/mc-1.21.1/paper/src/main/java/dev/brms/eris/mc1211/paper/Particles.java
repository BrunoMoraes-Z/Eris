// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.ParticleBurst;
import dev.brms.eris.bridge.ParticleData;
import dev.brms.eris.bridge.Vec3d;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Vibration;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.material.MaterialData;

/**
 * One {@code spawnParticle} call as an immutable {@link ParticleBurst}, with the checks and
 * messages of Paper's {@code CraftParticle#createParticleParam} (ADR-066). Everything the plugin
 * can still change (colours, stacks, locations) is read here, on the calling thread.
 */
final class Particles {

    private Particles() {}

    static ParticleBurst burst(
            ErisServer server,
            Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {
        ParticleData converted = data(server, particle, data);
        return new ParticleBurst(
                particle.getKey().toString(),
                converted,
                new Vec3d(x, y, z),
                count,
                new Vec3d(offsetX, offsetY, offsetZ),
                extra,
                force);
    }

    @SuppressWarnings({"deprecation", "removal"}) // old plugins pass MaterialData
    private static ParticleData data(ErisServer server, Particle particle, Object data) {
        Preconditions.checkArgument(particle != null, "particle cannot be null");
        if (data instanceof MaterialData legacy) {
            data = org.bukkit.Bukkit.getUnsafe().fromLegacy(legacy).createBlockData();
        }
        Class<?> type = particle.getDataType();
        if (type != Void.class) {
            Preconditions.checkArgument(data != null, "missing required data %s", type);
        }
        if (data == null) {
            return ParticleData.NONE;
        }
        Preconditions.checkArgument(
                type.isInstance(data), "data (%s) should be %s", data.getClass(), type);
        // By the particle's type, not the object's: DustTransition is a DustOptions too.
        if (type == Particle.DustTransition.class) {
            Particle.DustTransition dust = (Particle.DustTransition) data;
            return new ParticleData.DustTransition(
                    dust.getColor().asRGB(), dust.getToColor().asRGB(), dust.getSize());
        }
        if (type == Particle.DustOptions.class) {
            Particle.DustOptions dust = (Particle.DustOptions) data;
            return new ParticleData.Dust(dust.getColor().asRGB(), dust.getSize());
        }
        if (data instanceof ItemStack stack) {
            return new ParticleData.Item(server.items().snapshotOf(stack));
        }
        if (data instanceof BlockData block) {
            return new ParticleData.Block(ErisBlockData.asErisData(block).state());
        }
        if (data instanceof org.bukkit.Color color) {
            return new ParticleData.Tint(color.asARGB());
        }
        if (data instanceof Float roll) {
            return new ParticleData.Roll(roll);
        }
        if (data instanceof Integer delay) {
            return new ParticleData.Delay(delay);
        }
        if (data instanceof Vibration vibration) {
            return vibration(server, vibration);
        }
        throw new IllegalArgumentException("Unsupported particle data " + data.getClass());
    }

    private static ParticleData vibration(ErisServer server, Vibration vibration) {
        Vibration.Destination destination = vibration.getDestination();
        int arrival = vibration.getArrivalTime();
        if (destination instanceof Vibration.Destination.BlockDestination block) {
            Location at = block.getLocation();
            return new ParticleData.VibrationToBlock(
                    new BlockCoord(at.getBlockX(), at.getBlockY(), at.getBlockZ()), arrival);
        }
        if (destination instanceof Vibration.Destination.EntityDestination to) {
            if (to.getEntity() instanceof Player player) {
                var target = server.objects().bridgeOf(player);
                Preconditions.checkArgument(target != null, "The target player is not online");
                return new ParticleData.VibrationToEntity(target, arrival);
            }
            if (to.getEntity() instanceof ErisEntity entity) {
                return new ParticleData.VibrationToEntity(entity.entityBridge(), arrival);
            }
        }
        throw new IllegalArgumentException("Unknown vibration destination " + destination);
    }
}
