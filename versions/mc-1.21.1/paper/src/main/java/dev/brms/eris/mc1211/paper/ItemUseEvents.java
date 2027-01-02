// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockHarvest;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.BlockShear;
import dev.brms.eris.bridge.BucketEntity;
import dev.brms.eris.bridge.EntityDropItem;
import dev.brms.eris.bridge.EntityNaming;
import dev.brms.eris.bridge.EntityPlacement;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import io.papermc.paper.event.block.PlayerShearBlockEvent;
import io.papermc.paper.event.player.PlayerNameEntityEvent;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fish;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerBucketFishEvent;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * {@code PlayerBucketEntityEvent} with {@code PlayerBucketFishEvent}, {@code
 * PlayerHarvestBlockEvent}, {@code PlayerShearBlockEvent}, {@code PlayerNameEntityEvent}, {@code
 * EntityPlaceEvent} and {@code EntityDropItemEvent} (ADR-071 track I4).
 */
final class ItemUseEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    ItemUseEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        BlockCoord pos = at.pos();
        return world == null ? null : world.getBlockAt(pos.x(), pos.y(), pos.z());
    }

    private static EquipmentSlot hand(boolean offHand) {
        return offHand ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
    }

    private List<ItemStack> stacks(List<ItemSnapshot> items) {
        List<ItemStack> stacks = new ArrayList<>(items.size());
        for (ItemSnapshot item : items) {
            stacks.add(server.items().stack(item));
        }
        return stacks;
    }

    /** The stacks a handler left, or {@code before} itself when they are the same. */
    private List<ItemSnapshot> written(List<ItemSnapshot> before, List<ItemStack> after) {
        List<ItemSnapshot> now = new ArrayList<>(after.size());
        for (ItemStack stack : after) {
            if (stack != null && !stack.getType().isAir()) {
                now.add(server.items().snapshotOf(stack));
            }
        }
        return now.equals(before) ? before : now;
    }

    /** A fish gets the subclass, which has the handler list of the parent. */
    @SuppressWarnings("deprecation") // PlayerBucketFishEvent, which plugins still listen to
    void onBucketEntity(BucketEntity hook) {
        if (!manager.hasListeners(PlayerBucketEntityEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        Entity entity = server.objects().entity(hook.entity());
        if (entity == null) {
            return;
        }
        ItemSnapshot was = hook.result();
        ItemStack bucket = server.items().stack(hook.bucket());
        ItemStack filled = server.items().stack(was);
        PlayerBucketEntityEvent event =
                entity instanceof Fish fish
                        ? new PlayerBucketFishEvent(
                                player, fish, bucket, filled, hand(hook.offHand()))
                        : new PlayerBucketEntityEvent(
                                player, entity, bucket, filled, hand(hook.offHand()));
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        ItemSnapshot now = server.items().snapshotOf(event.getEntityBucket());
        if (!now.equals(was)) {
            hook.result(now);
        }
    }

    void onHarvest(BlockHarvest hook) {
        if (!manager.hasListeners(PlayerHarvestBlockEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        List<ItemSnapshot> before = hook.items();
        var event =
                new PlayerHarvestBlockEvent(
                        server.objects().player(hook.player()),
                        block,
                        hand(hook.offHand()),
                        stacks(before));
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        List<ItemSnapshot> now = written(before, event.getItemsHarvested());
        if (now != before) {
            hook.items(now);
        }
    }

    void onShearBlock(BlockShear hook) {
        if (!manager.hasListeners(PlayerShearBlockEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        List<ItemSnapshot> before = hook.drops();
        var event =
                new PlayerShearBlockEvent(
                        server.objects().player(hook.player()),
                        block,
                        server.objects().mirror(hook.item()),
                        hand(hook.offHand()),
                        stacks(before));
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        List<ItemSnapshot> now = written(before, event.getDrops());
        if (now != before) {
            hook.drops(now);
        }
    }

    void onNameEntity(EntityNaming hook) {
        if (!manager.hasListeners(PlayerNameEntityEvent.class)) {
            return;
        }
        if (!(server.objects().entity(hook.entity()) instanceof LivingEntity entity)) {
            return;
        }
        var gson = GsonComponentSerializer.gson();
        Component name = hook.nameJson().map(gson::deserialize).orElse(null);
        var event =
                new PlayerNameEntityEvent(
                        server.objects().player(hook.player()), entity, name, hook.persistent());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        hook.persistent(event.isPersistent());
        if (event.getName() != name) {
            hook.nameJson(java.util.Optional.ofNullable(event.getName()).map(gson::serialize));
        }
        if (event.getEntity() != entity
                && event.getEntity() instanceof ErisEntity other
                && other.entityBridge() instanceof LivingEntityBridge living) {
            hook.entity(living);
        }
    }

    void onPlaceEntity(EntityPlacement hook) {
        if (!manager.hasListeners(EntityPlaceEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        Entity entity = server.objects().entity(hook.entity());
        if (block == null || entity == null) {
            return;
        }
        var event =
                new EntityPlaceEvent(
                        entity,
                        server.objects().player(hook.player()),
                        block,
                        BlockFace.valueOf(hook.side().name()),
                        hand(hook.offHand()));
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    void onDropItem(EntityDropItem hook) {
        if (!manager.hasListeners(EntityDropItemEvent.class)) {
            return;
        }
        Entity entity = server.objects().entity(hook.entity());
        if (entity == null || !(server.objects().entity(hook.item()) instanceof Item item)) {
            return;
        }
        var event = new EntityDropItemEvent(entity, item);
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }
}
