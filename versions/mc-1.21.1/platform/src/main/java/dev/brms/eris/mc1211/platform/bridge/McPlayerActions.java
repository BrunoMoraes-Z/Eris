// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.LifeNotes;
import dev.brms.eris.mc1211.platform.mixin.CooldownInstanceAccess;
import dev.brms.eris.mc1211.platform.mixin.ShotCooldownsAccess;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;

/**
 * What a plugin makes a player do (ADR-072, piece B1). Every action goes through the game's own
 * path, so mods and plugins are asked as for the player's own key press. Server thread only.
 */
final class McPlayerActions {

    private McPlayerActions() {}

    /**
     * Whether the player's files were written for the last time: a quit is under way and what is
     * changed now is lost, or doubled. Not {@code hasDisconnected}, which is true in the quit event
     * already, before the save.
     */
    static boolean saved(ServerPlayer player) {
        return ((LifeNotes) player).eris$quitSaved();
    }

    private static Optional<Item> item(String key) {
        ResourceLocation id = ResourceLocation.tryParse(key);
        // getOptional: the defaulted registry answers air for an unknown key.
        return id == null
                ? Optional.empty()
                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id);
    }

    static int itemCooldown(ServerPlayer player, String key) {
        Optional<Item> item = item(key);
        if (item.isEmpty()) {
            return 0;
        }
        ShotCooldownsAccess cooldowns = (ShotCooldownsAccess) player.getCooldowns();
        Object running = cooldowns.eris$entries().get(item.get());
        return running == null
                ? 0
                : Math.max(
                        0,
                        ((CooldownInstanceAccess) running).eris$endTime() - cooldowns.eris$tick());
    }

    static void setItemCooldown(ServerPlayer player, String key, int ticks) {
        item(key).ifPresent(item -> player.getCooldowns().addCooldown(item, Math.max(0, ticks)));
    }

    /**
     * Refused for a dead, removed or saved player, and whenever the plugins could not be asked: for
     * the block whose {@code BlockBreakEvent} is running, and past the depth of nested breaks. Air
     * is asked about and not broken, as on Paper.
     */
    static boolean breakBlock(ErisGameBridge bridge, ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        if (!player.isAlive()
                || saved(player)
                || BridgeReentry.holds(BridgeReentry.Kind.BLOCK_BREAK, level, pos.asLong())
                || BridgeReentry.full(BridgeReentry.Kind.BLOCK_BREAK)) {
            return false;
        }
        return bridge.mcBlocks()
                .hooksImpl()
                .nestedBreak(() -> {
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        CommonHooks.fireBlockBreak(
                                level, player.gameMode.getGameModeForPlayer(), player, pos, state);
                        return false;
                    }
                    return player.gameMode.destroyBlock(pos);
                });
    }

    static float digSpeed(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        BlockState state = level.getBlockState(pos);
        return state.getDestroyProgress(player, level, pos);
    }

    /**
     * The drop key, by the server: the client did not predict it, so it is told what the slot holds
     * now, whatever happened to the stack.
     */
    static boolean dropHeld(ServerPlayer player, boolean all) {
        // A dead player's items are the death drops; tossing one now would hand it out twice.
        if (player.isRemoved() || player.isDeadOrDying() || saved(player)) {
            return false;
        }
        try {
            return player.drop(all);
        } finally {
            resendHeld(player);
        }
    }

    private static void resendHeld(ServerPlayer player) {
        // A handler may have respawned or removed the player.
        if (player.connection == null) {
            return;
        }
        try {
            int slot = player.getInventory().selected;
            player.connection.send(
                    new ClientboundContainerSetSlotPacket(
                            ClientboundContainerSetSlotPacket.PLAYER_INVENTORY,
                            0,
                            slot,
                            player.getInventory().getItem(slot)));
        } catch (RuntimeException failure) {
            com.mojang.logging.LogUtils.getLogger()
                    .error("Could not tell a client what it holds", failure);
        }
    }

    /**
     * {@code ServerPlayer#startSleepInBed}, for a bed of the game or a mod. With {@code force}
     * every reason of the game but "already asleep or dead" is cleared, as on Paper, before the
     * mods and the plugins have their say.
     */
    static boolean sleepAt(ServerPlayer player, BlockPos pos, boolean force) {
        ServerLevel level = player.serverLevel();
        // The game accepts any block without a facing; only a bed is slept in.
        // A bed taken after the quit save would stay occupied.
        if (!player.isAlive()
                || saved(player)
                || !level.getBlockState(pos).isBed(level, pos, player)) {
            return false;
        }
        if (!force) {
            return player.startSleepInBed(pos).right().isPresent();
        }
        java.util.function.Consumer<CanPlayerSleepEvent> forced =
                event -> {
                    Player.BedSleepingProblem problem = event.getProblem();
                    if (event.getEntity() == player
                            && event.getPos().equals(pos)
                            && problem == event.getVanillaProblem()
                            && problem != Player.BedSleepingProblem.OTHER_PROBLEM) {
                        event.setProblem(null);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, CanPlayerSleepEvent.class, forced);
        try {
            return player.startSleepInBed(pos).right().isPresent();
        } finally {
            NeoForge.EVENT_BUS.unregister(forced);
        }
    }
}
