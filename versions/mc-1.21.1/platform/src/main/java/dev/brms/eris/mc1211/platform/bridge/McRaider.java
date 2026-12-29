// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.RaidBridge;
import dev.brms.eris.bridge.RaiderBridge;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;

/**
 * The raider members of an entity (ADR-070 Amendment A), resolved on every call. Each write is the
 * game's own setter, the one {@code CraftRaider} of Paper calls.
 */
final class McRaider implements RaiderBridge {

    private final McEntity entity;

    McRaider(McEntity entity) {
        this.entity = entity;
    }

    private Raider read() {
        return entity.live() instanceof Raider raider ? raider : null;
    }

    private Raider written(String operation) {
        entity.bridge.requireMainThread(operation);
        return entity.writable() instanceof Raider raider ? raider : null;
    }

    @Override
    public Optional<RaidBridge> raid() {
        entity.bridge.requireMainThread("raider raid");
        Raider raider = read();
        Raid raid = raider == null ? null : raider.getCurrentRaid();
        return raid == null ? Optional.empty() : Optional.of(new McRaid(entity.bridge, raid));
    }

    @Override
    public void setRaid(RaidBridge raid) {
        entity.bridge.requireMainThread("raider raid change");
        if (raid != null && !(raid instanceof McRaid)) {
            throw new IllegalArgumentException("Not a raid of this platform: " + raid);
        }
        Raider raider = written("raider raid change");
        if (raider != null) {
            raider.setCurrentRaid(raid == null ? null : ((McRaid) raid).game());
        }
    }

    @Override
    public int wave() {
        Raider raider = read();
        return raider == null ? 0 : raider.getWave();
    }

    @Override
    public void setWave(int wave) {
        Raider raider = written("raider wave");
        if (raider != null) {
            raider.setWave(wave);
        }
    }

    @Override
    public Optional<BlockCoord> patrolTarget() {
        Raider raider = read();
        BlockPos target = raider == null ? null : raider.getPatrolTarget();
        return target == null
                ? Optional.empty()
                : Optional.of(new BlockCoord(target.getX(), target.getY(), target.getZ()));
    }

    @Override
    public void setPatrolTarget(BlockCoord target) {
        Raider raider = written("raider patrol target");
        if (raider != null) {
            raider.setPatrolTarget(
                    target == null ? null : new BlockPos(target.x(), target.y(), target.z()));
        }
    }

    @Override
    public boolean isPatrolLeader() {
        Raider raider = read();
        return raider != null && raider.isPatrolLeader();
    }

    @Override
    public void setPatrolLeader(boolean leader) {
        Raider raider = written("raider patrol leader");
        if (raider != null) {
            raider.setPatrolLeader(leader);
        }
    }

    @Override
    public boolean canJoinRaid() {
        Raider raider = read();
        return raider != null && raider.canJoinRaid();
    }

    @Override
    public void setCanJoinRaid(boolean join) {
        Raider raider = written("raider joining");
        if (raider != null) {
            raider.setCanJoinRaid(join);
        }
    }

    @Override
    public int ticksOutsideRaid() {
        Raider raider = read();
        return raider == null ? 0 : raider.getTicksOutsideRaid();
    }

    @Override
    public void setTicksOutsideRaid(int ticks) {
        Raider raider = written("raider ticks outside the raid");
        if (raider != null) {
            raider.setTicksOutsideRaid(ticks);
        }
    }

    @Override
    public boolean isCelebrating() {
        Raider raider = read();
        return raider != null && raider.isCelebrating();
    }

    @Override
    public void setCelebrating(boolean celebrating) {
        Raider raider = written("raider celebration");
        if (raider != null) {
            raider.setCelebrating(celebrating);
        }
    }

    @Override
    public Optional<String> celebrationSoundKey() {
        Raider raider = read();
        SoundEvent sound = raider == null ? null : raider.getCelebrateSound();
        ResourceLocation key = sound == null ? null : BuiltInRegistries.SOUND_EVENT.getKey(sound);
        return key == null ? Optional.empty() : Optional.of(key.toString());
    }
}
