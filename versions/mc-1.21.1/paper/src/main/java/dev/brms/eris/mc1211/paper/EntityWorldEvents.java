// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.EntityBlockChange;
import dev.brms.eris.bridge.EntityBlockForm;
import dev.brms.eris.bridge.EntityBlockUse;
import dev.brms.eris.bridge.PlayerBridge;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.EntityBreakDoorEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.player.PlayerInteractEvent;

/**
 * The Bukkit events behind the hooks of entities that change blocks (ADR-045 section 5). Each
 * handler checks for a listener before it builds anything, and no block data or block state is
 * built before a listener reads it. The constructor arguments are those of {@code
 * CraftEventFactory} and {@code FarmBlock#fallOn} of Paper 1.21.1 build 133 (verified with {@code
 * javap}).
 */
final class EntityWorldEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    EntityWorldEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onChange(EntityBlockChange hook) {
        // EntityBreakDoorEvent has no handler list of its own.
        if (!manager.hasListeners(EntityChangeBlockEvent.class)) {
            return;
        }
        Block block = block(hook.worldKey(), hook.position());
        if (block == null) {
            return;
        }
        Entity entity = server.objects().entity(hook.entity());
        if (entity instanceof FallingBlockData falling) {
            falling.known(fallingData(hook, block));
        }
        EntityChangeBlockEvent event =
                hook.kind() == EntityBlockChange.Kind.BREAK_DOOR
                                && entity instanceof LivingEntity living
                        ? new LazyBreakDoorEvent(living, block, hook)
                        : new LazyChangeEvent(entity, block, hook);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    /**
     * A real player is a {@code PHYSICAL} interaction with no item, no hand and the face {@code
     * SELF}; every other entity an {@code EntityInteractEvent}.
     */
    void onUse(EntityBlockUse hook) {
        // Told apart by the bridge type, so that no wrapper is built without a listener.
        boolean real = hook.entity() instanceof PlayerBridge;
        if (!manager.hasListeners(real ? PlayerInteractEvent.class : EntityInteractEvent.class)) {
            return;
        }
        Block block = block(hook.worldKey(), hook.position());
        if (block == null) {
            return;
        }
        Entity entity = server.objects().entity(hook.entity());
        if (entity instanceof Player player) {
            PlayerInteractEvent event =
                    new PlayerInteractEvent(
                            player, Action.PHYSICAL, null, block, BlockFace.SELF, null);
            manager.callEvent(event);
            // Paper's plain isCancelled: the use of the block was denied.
            if (event.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) {
                hook.cancelled(true);
            }
            return;
        }
        EntityInteractEvent event = new EntityInteractEvent(entity, block);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onForm(EntityBlockForm hook) {
        // EntityBlockFormEvent has no handler list of its own.
        if (!manager.hasListeners(BlockFormEvent.class)) {
            return;
        }
        Block block = block(hook.worldKey(), hook.position());
        if (block == null) {
            return;
        }
        LazyFormEvent event =
                new LazyFormEvent(server.objects().entity(hook.entity()), block, hook);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        // As Paper's state.update(true): what the listeners left in the state is what is set.
        if (event.state != null) {
            String now = ((ErisBlockData) event.state.getBlockData()).state();
            if (!now.equals(hook.newState())) {
                hook.newState(now);
            }
        }
    }

    /**
     * The state a falling block carries, which the bridge does not tell: at the take-off (what is
     * set is air or a fluid) the block still at the position, without water as the falling entity
     * has it; at the landing what is about to be placed.
     */
    private BlockData fallingData(EntityBlockChange hook, Block block) {
        BlockData to = data(hook);
        Material left = to.getMaterial();
        if (left != Material.AIR && left != Material.WATER && left != Material.LAVA) {
            return to;
        }
        String at = ((ErisBlockData) block.getBlockData()).state();
        return server.blocks().data(at.replace("waterlogged=true", "waterlogged=false"));
    }

    private Block block(String worldKey, BlockCoord at) {
        ErisWorld world = server.objects().worldByKey(worldKey);
        return world == null ? null : world.getBlockAt(at.x(), at.y(), at.z());
    }

    private BlockData data(EntityBlockChange hook) {
        return server.blocks().data(hook.newState());
    }

    /**
     * The event takes its {@code BlockData} in the constructor, so it gets none there and both
     * readers of that field are overridden.
     */
    private final class LazyChangeEvent extends EntityChangeBlockEvent {

        private final EntityBlockChange hook;
        private BlockData to;

        LazyChangeEvent(Entity entity, Block block, EntityBlockChange hook) {
            super(entity, block, null);
            this.hook = hook;
        }

        private BlockData to() {
            if (to == null) {
                to = data(hook);
            }
            return to;
        }

        @Override
        public Material getTo() {
            return to().getMaterial();
        }

        @Override
        public BlockData getBlockData() {
            return to().clone();
        }

        @Override
        public String getEventName() {
            return "EntityChangeBlockEvent";
        }
    }

    /** {@link LazyChangeEvent} for a door: a subclass WorldGuard tests with {@code instanceof}. */
    private final class LazyBreakDoorEvent extends EntityBreakDoorEvent {

        private final EntityBlockChange hook;
        private BlockData to;

        LazyBreakDoorEvent(LivingEntity entity, Block block, EntityBlockChange hook) {
            super(entity, block, null);
            this.hook = hook;
        }

        private BlockData to() {
            if (to == null) {
                to = data(hook);
            }
            return to;
        }

        @Override
        public Material getTo() {
            return to().getMaterial();
        }

        @Override
        public BlockData getBlockData() {
            return to().clone();
        }

        @Override
        public String getEventName() {
            return "EntityBreakDoorEvent";
        }
    }

    private final class LazyFormEvent extends EntityBlockFormEvent {

        private final EntityBlockForm hook;
        private ErisBlockState state;

        LazyFormEvent(Entity entity, Block block, EntityBlockForm hook) {
            super(entity, block, null);
            this.hook = hook;
        }

        @Override
        public BlockState getNewState() {
            if (state == null) {
                state =
                        server.objects()
                                .blockState(
                                        (ErisBlock) getBlock(),
                                        server.blocks().data(hook.newState()),
                                        true);
            }
            return state;
        }

        @Override
        public String getEventName() {
            return "EntityBlockFormEvent";
        }
    }
}
