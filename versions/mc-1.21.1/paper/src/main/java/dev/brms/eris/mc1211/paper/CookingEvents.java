// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.CampfireCook;
import dev.brms.eris.bridge.Compost;
import dev.brms.eris.bridge.CookStart;
import dev.brms.eris.bridge.CrafterCraft;
import dev.brms.eris.bridge.ItemSnapshot;
import io.papermc.paper.event.block.CompostItemEvent;
import io.papermc.paper.event.entity.EntityCompostItemEvent;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.event.block.BlockCookEvent;
import org.bukkit.event.block.BrewingStartEvent;
import org.bukkit.event.block.CampfireStartEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.ItemStack;

/**
 * {@code CompostItemEvent}, {@code EntityCompostItemEvent}, {@code BrewingStartEvent}, {@code
 * CampfireStartEvent}, {@code BlockCookEvent} of a campfire and {@code CrafterCraftEvent} (ADR-071
 * track I7).
 */
final class CookingEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    CookingEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        BlockCoord pos = at.pos();
        return world == null ? null : world.getBlockAt(pos.x(), pos.y(), pos.z());
    }

    /** The entity event has the handler list of {@code CompostItemEvent}. */
    void onCompost(Compost hook) {
        if (!manager.hasListeners(CompostItemEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        ItemStack item = server.items().stack(hook.item());
        CompostItemEvent event;
        if (hook.entity().isPresent()) {
            Entity entity = server.objects().entity(hook.entity().get());
            if (entity == null) {
                return;
            }
            event = new EntityCompostItemEvent(entity, block, item, hook.raises());
        } else {
            event = new CompostItemEvent(block, item, hook.raises());
        }
        manager.callEvent(event);
        hook.raises(event.willRaiseLevel());
        if (event instanceof EntityCompostItemEvent entity) {
            hook.cancelled(entity.isCancelled());
        }
    }

    /** Both events are in the handler list of {@code InventoryBlockStartEvent}. */
    void onCookStart(CookStart hook) {
        Class<? extends org.bukkit.event.Event> type =
                hook.kind() == CookStart.Kind.BREWING
                        ? BrewingStartEvent.class
                        : CampfireStartEvent.class;
        if (!manager.hasListeners(type)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        ItemStack source = server.items().stack(hook.item());
        if (hook.kind() == CookStart.Kind.BREWING) {
            @SuppressWarnings("removal") // the constructor Paper uses
            BrewingStartEvent event = new BrewingStartEvent(block, source, hook.total());
            manager.callEvent(event);
            hook.total(event.getBrewingTime());
            hook.recipeTotal(event.getRecipeBrewTime());
            return;
        }
        CampfireRecipe recipe =
                (CampfireRecipe)
                        BukkitRecipes.cooking(server, hook.recipe().orElseThrow(), hook.item());
        var event = new CampfireStartEvent(block, source, recipe);
        event.setTotalCookTime(hook.total());
        manager.callEvent(event);
        hook.total(event.getTotalCookTime());
    }

    /** {@code FurnaceSmeltEvent} is a subclass in the same handler list. */
    void onCampfireCook(CampfireCook hook) {
        if (!manager.hasListeners(BlockCookEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        ItemSnapshot was = hook.result();
        var event =
                new BlockCookEvent(
                        block,
                        server.items().stack(hook.source()),
                        server.items().stack(was),
                        BukkitRecipes.cooking(server, hook.recipe(), hook.source()));
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        ItemSnapshot now = server.items().snapshotOf(event.getResult());
        if (now != was && !(now.isEmpty() && was.isEmpty())) {
            hook.result(now);
        }
    }

    void onCrafter(CrafterCraft hook) {
        if (!manager.hasListeners(CrafterCraftEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        ItemSnapshot was = hook.result();
        ItemStack result = server.items().stack(was);
        var recipe =
                BukkitRecipes.crafting(
                        server,
                        hook.recipeKey(),
                        server.bridge().recipes().byKey(hook.recipeKey()).orElse(null),
                        result);
        var event = new CrafterCraftEvent(block, recipe, result);
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        ItemSnapshot now = server.items().snapshotOf(event.getResult());
        if (now != was && !(now.isEmpty() && was.isEmpty())) {
            hook.result(now);
        }
    }
}
