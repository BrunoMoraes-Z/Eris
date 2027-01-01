// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.LootFill;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.LootMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

/**
 * The loot hook (ADR-070 track L), fired by the loot Mixin for every container a loot table fills
 * on the server thread. Block and mob drops do not pass through it.
 */
final class ErisLootHooks implements LootMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<LootFill> loot;
    private final ActivatingHookPoint<LootFill> lootActive;
    // Server thread: the containers being asked about. A handler that puts the table back and reads
    // the slot fills that container again without asking (rule 6).
    private final List<Container> asking = new ArrayList<>();
    private boolean failed;
    // Guarded by this.
    private boolean closed;

    ErisLootHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.loot = new SimpleHookPoint<>("world.loot", logger);
        this.lootActive = new ActivatingHookPoint<>(loot, this::sync);
    }

    HookPoint<LootFill> loot() {
        return lootActive;
    }

    private synchronized void sync() {
        if (!closed) {
            LootMixinSupport.set(loot.hasSubscribers() ? this : null);
        }
    }

    synchronized void close() {
        closed = true;
        LootMixinSupport.clear(this);
    }

    @Override
    public List<Integer> slots(
            LootTable table,
            Container container,
            LootContext context,
            List<ItemStack> items,
            Supplier<List<Integer>> slots) {
        LootFill fill = null;
        List<ItemStack> rolled = null;
        List<ItemSnapshot> before = null;
        try {
            fill = payload(table, container, context, items);
        } catch (Throwable t) {
            failed(t);
        }
        if (fill == null) {
            return slots.get();
        }
        // Held until the slots are read: reading one rolls a table a handler put back.
        asking.add(container);
        try {
            try {
                rolled = new ArrayList<>(items);
                before = new ArrayList<>(fill.items());
                loot.fire(fill);
                if (fill.cancelled()) {
                    items.clear();
                    return new ArrayList<>();
                }
                write(items, rolled, before, fill.items(), container.getContainerSize());
            } catch (Throwable t) {
                failed(t);
            }
            return slots.get();
        } finally {
            asking.remove(asking.size() - 1);
        }
    }

    /** What the handlers are asked, or null when this fill is not asked about. */
    private LootFill payload(
            LootTable table, Container container, LootContext context, List<ItemStack> items) {
        ServerLevel level = context.getLevel();
        if (!loot.hasSubscribers()
                || PromotionGuard.active()
                || !level.getServer().isSameThread()
                || asked(container)) {
            return null;
        }
        // A table a mod builds in code has no key to tell a plugin.
        ResourceLocation key = table.getLootTableId();
        McWorld world = bridge.worldOf(level);
        Entity looted = context.getParamOrNull(LootContextParams.THIS_ENTITY);
        Vec3 origin = context.getParamOrNull(LootContextParams.ORIGIN);
        if (origin == null && looted != null) {
            origin = looted.position();
        }
        if (key == null || world == null || origin == null) {
            return null;
        }
        Entity attacker = context.getParamOrNull(LootContextParams.ATTACKING_ENTITY);
        List<ItemSnapshot> snapshots = new ArrayList<>(items.size());
        for (ItemStack stack : items) {
            snapshots.add(bridge.itemCodec().snapshot(stack));
        }
        return new LootFill(
                world,
                key.toString(),
                view(level, world, container),
                Optional.ofNullable(looted).map(bridge::entity),
                // Only a player, as Paper: NeoForge names a chest minecart itself.
                attacker instanceof Player
                        ? Optional.<EntityBridge>of(bridge.entity(attacker))
                        : Optional.empty(),
                new LocationRecord(world.key(), origin.x, origin.y, origin.z, 0, 0),
                context.getLuck(),
                snapshots,
                false);
    }

    private boolean asked(Container container) {
        for (Container other : asking) {
            if (other == container) {
                return true;
            }
        }
        return false;
    }

    private Optional<InventoryBridge> view(ServerLevel level, McWorld world, Container container) {
        // A broken chest rolls its table while dropping its contents, after the block is gone and
        // before the block entity is: still a block's inventory.
        if (container instanceof BlockEntity block
                && block.getLevel() == level
                && !block.isRemoved()) {
            BlockPos pos = block.getBlockPos();
            return Optional.of(
                    McInventory.ofBlock(
                            bridge,
                            container,
                            new LocationRecord(
                                    world.key(), pos.getX(), pos.getY(), pos.getZ(), 0, 0)));
        }
        return Optional.of(McInventory.ofContainer(bridge, container, null));
    }

    /**
     * Puts the handler's list into {@code items}, building every stack first so that a list that
     * cannot be built leaves the rolled one. An unchanged entry is the game's own object, once.
     */
    private void write(
            List<ItemStack> items,
            List<ItemStack> rolled,
            List<ItemSnapshot> before,
            List<ItemSnapshot> after,
            int slots) {
        if (same(before, after, rolled.size())) {
            return;
        }
        boolean[] used = new boolean[rolled.size()];
        List<ItemStack> built = new ArrayList<>(after.size());
        for (ItemSnapshot snapshot : after) {
            int known = -1;
            for (int i = 0; i < used.length && known < 0; i++) {
                if (!used[i] && before.get(i) == snapshot) {
                    known = i;
                }
            }
            if (known >= 0) {
                used[known] = true;
                built.add(rolled.get(known));
            } else if (snapshot != null) {
                add(built, bridge.itemCodec().toStack(snapshot), slots);
            }
        }
        items.clear();
        items.addAll(built);
    }

    /** Whether the handler left the list as it got it; {@code before} is a copy it cannot reach. */
    private static boolean same(List<ItemSnapshot> before, List<ItemSnapshot> after, int size) {
        if (after.size() != size) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            if (before.get(i) != after.get(i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * A stack over 99 cannot be saved: it is split, at most one piece per slot of the container.
     */
    private static void add(List<ItemStack> built, ItemStack stack, int slots) {
        if (stack.getCount() <= Item.ABSOLUTE_MAX_STACK_SIZE) {
            built.add(stack);
            return;
        }
        for (int i = 0; i < slots && !stack.isEmpty(); i++) {
            built.add(stack.split(stack.getMaxStackSize()));
        }
    }

    private void failed(Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris loot hook failed and was skipped (the game goes on): " + t);
        }
    }
}
