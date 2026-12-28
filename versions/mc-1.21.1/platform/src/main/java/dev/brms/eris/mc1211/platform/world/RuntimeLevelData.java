// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import java.util.UUID;
import java.util.function.LongSupplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.timers.TimerQueue;

/**
 * The level data of a plugin world: its own {@link PrimaryLevelData} for everything but the game
 * time, which is the server's in every world, because mods compare times taken in different
 * dimensions (ADR-068 section 5).
 */
public final class RuntimeLevelData implements ServerLevelData {

    private final PrimaryLevelData own;
    private final LongSupplier gameTime;

    RuntimeLevelData(PrimaryLevelData own, LongSupplier gameTime) {
        this.own = own;
        this.gameTime = gameTime;
    }

    PrimaryLevelData primary() {
        return own;
    }

    /** Whether this world's own terrain is flat. */
    boolean isFlat() {
        return own.isFlatWorld();
    }

    /** The seed and the structures flag of this world, not the server's. */
    public WorldOptions worldOptions() {
        return own.worldGenOptions();
    }

    @Override
    public long getGameTime() {
        return gameTime.getAsLong();
    }

    /** The server's game time is advanced by the overworld only. */
    @Override
    public void setGameTime(long time) {}

    @Override
    public String getLevelName() {
        return own.getLevelName();
    }

    @Override
    public BlockPos getSpawnPos() {
        return own.getSpawnPos();
    }

    @Override
    public float getSpawnAngle() {
        return own.getSpawnAngle();
    }

    @Override
    public void setSpawn(BlockPos pos, float angle) {
        own.setSpawn(pos, angle);
    }

    @Override
    public long getDayTime() {
        return own.getDayTime();
    }

    @Override
    public void setDayTime(long time) {
        own.setDayTime(time);
    }

    @Override
    public float getDayTimeFraction() {
        return own.getDayTimeFraction();
    }

    @Override
    public float getDayTimePerTick() {
        return own.getDayTimePerTick();
    }

    @Override
    public void setDayTimeFraction(float fraction) {
        own.setDayTimeFraction(fraction);
    }

    @Override
    public void setDayTimePerTick(float perTick) {
        own.setDayTimePerTick(perTick);
    }

    @Override
    public boolean isThundering() {
        return own.isThundering();
    }

    @Override
    public void setThundering(boolean thundering) {
        own.setThundering(thundering);
    }

    @Override
    public int getThunderTime() {
        return own.getThunderTime();
    }

    @Override
    public void setThunderTime(int ticks) {
        own.setThunderTime(ticks);
    }

    @Override
    public boolean isRaining() {
        return own.isRaining();
    }

    @Override
    public void setRaining(boolean raining) {
        own.setRaining(raining);
    }

    @Override
    public int getRainTime() {
        return own.getRainTime();
    }

    @Override
    public void setRainTime(int ticks) {
        own.setRainTime(ticks);
    }

    @Override
    public int getClearWeatherTime() {
        return own.getClearWeatherTime();
    }

    @Override
    public void setClearWeatherTime(int ticks) {
        own.setClearWeatherTime(ticks);
    }

    @Override
    public boolean isHardcore() {
        return own.isHardcore();
    }

    @Override
    public GameRules getGameRules() {
        return own.getGameRules();
    }

    @Override
    public Difficulty getDifficulty() {
        return own.getDifficulty();
    }

    @Override
    public boolean isDifficultyLocked() {
        return own.isDifficultyLocked();
    }

    @Override
    public GameType getGameType() {
        return own.getGameType();
    }

    @Override
    public void setGameType(GameType type) {
        own.setGameType(type);
    }

    @Override
    public boolean isAllowCommands() {
        return own.isAllowCommands();
    }

    @Override
    public boolean isInitialized() {
        return own.isInitialized();
    }

    @Override
    public void setInitialized(boolean initialized) {
        own.setInitialized(initialized);
    }

    @Override
    public void setWorldBorder(WorldBorder.Settings border) {
        own.setWorldBorder(border);
    }

    @Override
    public WorldBorder.Settings getWorldBorder() {
        return own.getWorldBorder();
    }

    @Override
    public TimerQueue<MinecraftServer> getScheduledEvents() {
        return own.getScheduledEvents();
    }

    @Override
    public int getWanderingTraderSpawnDelay() {
        return own.getWanderingTraderSpawnDelay();
    }

    @Override
    public void setWanderingTraderSpawnDelay(int delay) {
        own.setWanderingTraderSpawnDelay(delay);
    }

    @Override
    public int getWanderingTraderSpawnChance() {
        return own.getWanderingTraderSpawnChance();
    }

    @Override
    public void setWanderingTraderSpawnChance(int chance) {
        own.setWanderingTraderSpawnChance(chance);
    }

    @Nullable
    @Override
    public UUID getWanderingTraderId() {
        return own.getWanderingTraderId();
    }

    @Override
    public void setWanderingTraderId(UUID id) {
        own.setWanderingTraderId(id);
    }
}
