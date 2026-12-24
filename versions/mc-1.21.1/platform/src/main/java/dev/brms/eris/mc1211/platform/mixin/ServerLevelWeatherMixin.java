// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.bridge.WeatherChange;
import dev.brms.eris.mc1211.platform.WeatherMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.ServerLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-050 weather ({@code WeatherChangeEvent}, {@code ThunderChangeEvent}). NeoForge has no weather
 * event, and the level data that is written does not know its world, so the calls are wrapped in
 * the three methods of {@code ServerLevel} that make them.
 */
@Mixin(value = ServerLevel.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerLevelWeatherMixin {

    /**
     * Target: {@code setRaining} in {@code advanceWeatherCycle}. Reason: the weather cycle (rain).
     */
    @WrapWithCondition(
            method = "advanceWeatherCycle()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/ServerLevelData;setRaining(Z)V"),
            require = 1)
    private boolean eris$naturalRain(ServerLevelData data, boolean state) {
        WeatherMixinSupport.Handler handler = WeatherMixinSupport.handler();
        return handler == null
                || handler.allows(
                        (ServerLevel) (Object) this,
                        data,
                        WeatherChange.Kind.RAIN,
                        state,
                        WeatherChange.Cause.NATURAL);
    }

    /**
     * Target: {@code setThundering} in {@code advanceWeatherCycle}. Reason: the weather cycle
     * (thunder).
     */
    @WrapWithCondition(
            method = "advanceWeatherCycle()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/ServerLevelData;setThundering(Z)V"),
            require = 1)
    private boolean eris$naturalThunder(ServerLevelData data, boolean state) {
        WeatherMixinSupport.Handler handler = WeatherMixinSupport.handler();
        return handler == null
                || handler.allows(
                        (ServerLevel) (Object) this,
                        data,
                        WeatherChange.Kind.THUNDER,
                        state,
                        WeatherChange.Cause.NATURAL);
    }

    /**
     * Target: {@code setRaining} in {@code setWeatherParameters}. Reason: {@code /weather} and mods
     * (rain).
     */
    @WrapWithCondition(
            method = "setWeatherParameters(IIZZ)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/ServerLevelData;setRaining(Z)V"),
            require = 1)
    private boolean eris$commandRain(ServerLevelData data, boolean state) {
        WeatherMixinSupport.Handler handler = WeatherMixinSupport.handler();
        return handler == null
                || handler.allows(
                        (ServerLevel) (Object) this,
                        data,
                        WeatherChange.Kind.RAIN,
                        state,
                        WeatherChange.Cause.COMMAND);
    }

    /**
     * Target: {@code setThundering} in {@code setWeatherParameters}. Reason: {@code /weather} and
     * mods (thunder).
     */
    @WrapWithCondition(
            method = "setWeatherParameters(IIZZ)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/ServerLevelData;setThundering(Z)V"),
            require = 1)
    private boolean eris$commandThunder(ServerLevelData data, boolean state) {
        WeatherMixinSupport.Handler handler = WeatherMixinSupport.handler();
        return handler == null
                || handler.allows(
                        (ServerLevel) (Object) this,
                        data,
                        WeatherChange.Kind.THUNDER,
                        state,
                        WeatherChange.Cause.COMMAND);
    }

    /**
     * Target: {@code setRaining} in {@code resetWeatherCycle}. Reason: the reset after sleeping
     * (rain).
     */
    @WrapWithCondition(
            method = "resetWeatherCycle()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/ServerLevelData;setRaining(Z)V"),
            require = 1)
    private boolean eris$sleepRain(ServerLevelData data, boolean state) {
        WeatherMixinSupport.Handler handler = WeatherMixinSupport.handler();
        return handler == null
                || handler.allows(
                        (ServerLevel) (Object) this,
                        data,
                        WeatherChange.Kind.RAIN,
                        state,
                        WeatherChange.Cause.SLEEP);
    }

    /**
     * Target: {@code setThundering} in {@code resetWeatherCycle}. Reason: the reset after sleeping
     * (thunder).
     */
    @WrapWithCondition(
            method = "resetWeatherCycle()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/ServerLevelData;setThundering(Z)V"),
            require = 1)
    private boolean eris$sleepThunder(ServerLevelData data, boolean state) {
        WeatherMixinSupport.Handler handler = WeatherMixinSupport.handler();
        return handler == null
                || handler.allows(
                        (ServerLevel) (Object) this,
                        data,
                        WeatherChange.Kind.THUNDER,
                        state,
                        WeatherChange.Cause.SLEEP);
    }
}
