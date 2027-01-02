// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Entry of the anvil, stonecutter, loom and beacon Mixins into the bridge (ADR-071 track I6). Each
 * handler is null unless a plugin listens to its event.
 */
public final class StationMixinSupport {

    /** Implemented by the bridge; never throws. */
    public interface AnvilHandler {
        /**
         * What becomes of the anvil at {@code pos}, which is {@code current} and which the game is
         * about to turn into {@code damaged} (null: it breaks).
         */
        Damage damage(
                Player player,
                Level level,
                BlockPos pos,
                BlockState current,
                @Nullable BlockState damaged);
    }

    /**
     * @param refused the anvil stays as it is
     * @param state what the anvil becomes otherwise, null to break it
     */
    public record Damage(boolean refused, @Nullable BlockState state) {}

    /** Implemented by the bridge; never throws. */
    public interface PickHandler {
        /**
         * The recipe or pattern index the menu is to take for the pick of {@code index}, or -1 to
         * take none.
         */
        int pick(Player player, AbstractContainerMenu menu, int index);
    }

    /** Implemented by the bridge; never throws. */
    public interface BeaconHandler {
        /** The effects to set, or null to set none and take nothing. */
        Choice choose(
                BeaconMenu menu,
                Optional<Holder<MobEffect>> primary,
                Optional<Holder<MobEffect>> secondary);
    }

    /** What a beacon is to be set to, and whether the payment is taken. */
    public record Choice(
            Optional<Holder<MobEffect>> primary,
            Optional<Holder<MobEffect>> secondary,
            boolean consume) {}

    private static volatile AnvilHandler anvil;
    private static volatile PickHandler pick;
    private static volatile BeaconHandler beacon;

    private StationMixinSupport() {}

    public static AnvilHandler anvil() {
        return anvil;
    }

    public static void anvil(AnvilHandler value) {
        anvil = value;
    }

    public static PickHandler pick() {
        return pick;
    }

    public static void pick(PickHandler value) {
        pick = value;
    }

    public static BeaconHandler beacon() {
        return beacon;
    }

    public static void beacon(BeaconHandler value) {
        beacon = value;
    }
}
