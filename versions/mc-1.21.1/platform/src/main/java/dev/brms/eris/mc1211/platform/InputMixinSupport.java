// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.RecipeBookType;

/**
 * Entry of the player input Mixins into the bridge (ADR-071 track A1). Each switch is one volatile
 * handler field, null unless a plugin listens. Every method runs on the server thread and never
 * throws.
 */
public final class InputMixinSupport {

    /** Sneaking, sprinting and flying. */
    public interface Toggles {
        /**
         * A sneak or sprint command packet; other commands are not asked about.
         *
         * @return true when a plugin refused the command
         */
        boolean command(ServerPlayer player, ServerboundPlayerCommandPacket.Action action);

        /** A passenger's sneak flag is about to change. */
        boolean riderSneak(ServerPlayer player, boolean sneaking);

        /** A player the game allows to fly is about to start or stop. */
        boolean flight(ServerPlayer player, boolean flying);
    }

    public interface Swings {
        /**
         * @return true when a plugin refused the swing
         */
        boolean swing(ServerPlayer player, InteractionHand hand);
    }

    public interface Options {
        /** Before the new settings are applied. */
        void changing(ServerPlayer player, ClientInformation next);

        /** A login applied the settings of the configuration phase to its new player. */
        void login(ServerPlayer player, ClientInformation next);
    }

    public interface PackStatuses {
        void answered(ServerPlayer player, ServerboundResourcePackPacket packet);
    }

    public interface RecipeBooks {
        /** Before the settings are stored. */
        void changing(ServerPlayer player, RecipeBookType book, boolean open, boolean filtering);
    }

    public interface UnknownEntities {
        void used(ServerPlayer player, int entityId, ServerboundInteractPacket packet);
    }

    private static volatile Toggles toggles;
    private static volatile Swings swings;
    private static volatile Options options;
    private static volatile PackStatuses packStatuses;
    private static volatile RecipeBooks recipeBooks;
    private static volatile UnknownEntities unknownEntities;

    private InputMixinSupport() {}

    /** Removes {@code owner} wherever it is installed, and leaves a newer bridge's handlers. */
    public static synchronized void release(Object owner) {
        toggles = toggles == owner ? null : toggles;
        swings = swings == owner ? null : swings;
        options = options == owner ? null : options;
        packStatuses = packStatuses == owner ? null : packStatuses;
        recipeBooks = recipeBooks == owner ? null : recipeBooks;
        unknownEntities = unknownEntities == owner ? null : unknownEntities;
    }

    public static Toggles toggles() {
        return toggles;
    }

    public static Swings swings() {
        return swings;
    }

    public static Options options() {
        return options;
    }

    public static PackStatuses packStatuses() {
        return packStatuses;
    }

    public static RecipeBooks recipeBooks() {
        return recipeBooks;
    }

    public static UnknownEntities unknownEntities() {
        return unknownEntities;
    }

    public static void toggles(Toggles value) {
        toggles = value;
    }

    public static void swings(Swings value) {
        swings = value;
    }

    public static void options(Options value) {
        options = value;
    }

    public static void packStatuses(PackStatuses value) {
        packStatuses = value;
    }

    public static void recipeBooks(RecipeBooks value) {
        recipeBooks = value;
    }

    public static void unknownEntities(UnknownEntities value) {
        unknownEntities = value;
    }
}
