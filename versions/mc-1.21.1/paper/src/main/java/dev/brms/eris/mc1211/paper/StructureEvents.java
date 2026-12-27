// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockChanges;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFertilize;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.StructureGrow;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.bukkit.TreeType;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.world.StructureGrowEvent;

/**
 * {@code StructureGrowEvent} and {@code BlockFertilizeEvent} (ADR-064). The list of states is the
 * plugins' to edit: what they take out stays as it was, what they change is set as changed. States
 * a plugin adds have no place in {@link BlockChanges} and are ignored.
 */
final class StructureEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    StructureEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onStructure(StructureGrow hook) {
        if (!manager.hasListeners(StructureGrowEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        BlockCoord at = hook.position();
        States states = new States(world, hook.blocks());
        StructureGrowEvent event =
                new StructureGrowEvent(
                        world.getBlockAt(at.x(), at.y(), at.z()).getLocation(),
                        hook.featureKey().map(Trees::type).orElse(TreeType.TREE),
                        hook.fromBonemeal(),
                        player(hook.player()),
                        states.list);
        manager.callEvent(event);
        states.writeBack(event.getBlocks());
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    /**
     * After {@link #onStructure} for a tree: the list holds what is left of it, and a refusal there
     * is the initial state, which a plugin may take back as on Paper.
     */
    void onFertilize(BlockFertilize hook) {
        if (!manager.hasListeners(BlockFertilizeEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        BlockCoord at = hook.position();
        States states = new States(world, hook.blocks());
        BlockFertilizeEvent event =
                new BlockFertilizeEvent(
                        world.getBlockAt(at.x(), at.y(), at.z()),
                        player(hook.player()),
                        states.list);
        event.setCancelled(hook.cancelled());
        manager.callEvent(event);
        states.writeBack(event.getBlocks());
        hook.cancelled(event.isCancelled());
    }

    private Player player(Optional<PlayerBridge> player) {
        return player.map(server.objects()::player).orElse(null);
    }

    /** The states handed to one event, and what each held before the plugins saw it. */
    private final class States {

        private final BlockChanges changes;
        private final ErisBlockState[] built;
        private final String[] data;
        private final List<BlockState> list;

        States(ErisWorld world, BlockChanges changes) {
            this.changes = changes;
            int size = changes.size();
            this.built = new ErisBlockState[size];
            this.data = new String[size];
            this.list = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                if (changes.isRemoved(i)) {
                    continue;
                }
                BlockCoord position = changes.position(i);
                built[i] =
                        server.objects()
                                .blockState(
                                        (ErisBlock)
                                                world.getBlockAt(
                                                        position.x(), position.y(), position.z()),
                                        server.blocks().data(changes.state(i)),
                                        true);
                data[i] = state(built[i]);
                list.add(built[i]);
            }
        }

        private static String state(ErisBlockState state) {
            return ((ErisBlockData) state.getBlockData()).state();
        }

        /** By identity: a plugin may hold the list, reorder it or take entries out of it. */
        void writeBack(List<BlockState> left) {
            Set<BlockState> kept = Collections.newSetFromMap(new IdentityHashMap<>(left.size()));
            kept.addAll(left);
            for (int i = 0; i < built.length; i++) {
                if (built[i] == null) {
                    continue;
                }
                if (!kept.contains(built[i])) {
                    changes.remove(i);
                } else if (!state(built[i]).equals(data[i])) {
                    changes.replace(i, state(built[i]));
                }
            }
        }
    }
}
