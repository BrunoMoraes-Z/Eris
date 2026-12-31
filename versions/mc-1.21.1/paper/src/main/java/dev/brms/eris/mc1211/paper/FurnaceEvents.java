// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.Brew;
import dev.brms.eris.bridge.BrewFuel;
import dev.brms.eris.bridge.FurnaceBurn;
import dev.brms.eris.bridge.FurnaceExtract;
import dev.brms.eris.bridge.FurnaceSmelt;
import dev.brms.eris.bridge.FurnaceStart;
import dev.brms.eris.bridge.ItemSnapshot;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.BrewingStandFuelEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** The Bukkit events behind the furnace and brewing stand hooks (ADR-070, tracks B and M). */
final class FurnaceEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    FurnaceEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onBurn(FurnaceBurn hook) {
        if (!manager.hasListeners(FurnaceBurnEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        FurnaceBurnEvent event =
                new FurnaceBurnEvent(block, server.objects().mirror(hook.fuel()), hook.ticks());
        event.setBurning(hook.burning());
        event.setConsumeFuel(hook.consume());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        hook.ticks(event.getBurnTime());
        hook.burning(event.isBurning());
        hook.consume(event.willConsumeFuel());
    }

    void onStartSmelt(FurnaceStart hook) {
        if (!manager.hasListeners(FurnaceStartSmeltEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        FurnaceStartSmeltEvent event =
                new FurnaceStartSmeltEvent(
                        block,
                        server.objects().mirror(hook.source()),
                        BukkitRecipes.cooking(server, hook.recipe(), hook.source().get()),
                        hook.totalTicks());
        manager.callEvent(event);
        hook.totalTicks(event.getTotalCookTime());
    }

    void onSmelt(FurnaceSmelt hook) {
        if (!manager.hasListeners(FurnaceSmeltEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        ItemSnapshot was = hook.result();
        FurnaceSmeltEvent event =
                new FurnaceSmeltEvent(
                        block,
                        server.objects().mirror(hook.source()),
                        server.items().stack(was),
                        BukkitRecipes.cooking(server, hook.recipe(), hook.source().get()));
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        ItemSnapshot now = server.items().snapshotOf(event.getResult());
        if (now != was && !(now.isEmpty() && was.isEmpty())) {
            hook.result(now);
        }
    }

    void onBrewFuel(BrewFuel hook) {
        if (!manager.hasListeners(BrewingStandFuelEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        BrewingStandFuelEvent event =
                new BrewingStandFuelEvent(
                        block, server.objects().mirror(hook.fuel()), hook.power());
        event.setConsuming(hook.consume());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        hook.power(event.getFuelPower());
        hook.consume(event.isConsuming());
    }

    void onBrew(Brew hook) {
        if (!manager.hasListeners(BrewEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null || !(block.getState(false) instanceof InventoryHolder stand)) {
            return;
        }
        BrewerInventory contents =
                (BrewerInventory)
                        server.objects()
                                .newInventory(
                                        hook.stand(),
                                        new Containers.StateHolder(
                                                stand, InventoryType.BREWING, block.getLocation()));
        List<ItemStack> results = new ArrayList<>(3);
        for (ItemSnapshot result : hook.results()) {
            results.add(server.items().stack(result));
        }
        BrewEvent event = new BrewEvent(block, contents, results, hook.fuel());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        if (event.isCancelled()) {
            return;
        }
        // As Paper: a place the list no longer has is emptied, more than three are ignored.
        for (int i = 0; i < 3; i++) {
            ItemSnapshot was = hook.results().get(i);
            ItemSnapshot now =
                    server.items().snapshotOf(i < results.size() ? results.get(i) : null);
            if (now != was && !(now.isEmpty() && was.isEmpty())) {
                hook.results().set(i, now);
            }
        }
    }

    void onExtract(FurnaceExtract hook) {
        if (!manager.hasListeners(FurnaceExtractEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        Player player = server.objects().player(hook.player());
        FurnaceExtractEvent event =
                new FurnaceExtractEvent(
                        player,
                        block,
                        server.items().materialOf(hook.item().typeKey()),
                        hook.amount(),
                        hook.experience());
        manager.callEvent(event);
        hook.experience(event.getExpToDrop());
    }

    private Block block(BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        return world == null ? null : world.getBlockAt(at.pos().x(), at.pos().y(), at.pos().z());
    }
}
