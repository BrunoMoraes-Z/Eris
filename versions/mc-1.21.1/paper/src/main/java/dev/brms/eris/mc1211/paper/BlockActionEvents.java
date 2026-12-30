// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BellAction;
import dev.brms.eris.bridge.BlockCanBuild;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.BreakProgress;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.NotePlay;
import dev.brms.eris.bridge.TntPrime;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Instrument;
import org.bukkit.Note;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Raider;
import org.bukkit.event.block.BellResonateEvent;
import org.bukkit.event.block.BellRingEvent;
import org.bukkit.event.block.BlockCanBuildEvent;
import org.bukkit.event.block.NotePlayEvent;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * {@code TNTPrimeEvent} (Bukkit's, then Paper's, as Paper does), the three bell events, {@code
 * NotePlayEvent}, {@code BlockCanBuildEvent} and {@code BlockBreakProgressUpdateEvent} (ADR-071
 * track B6).
 */
@SuppressWarnings({"deprecation", "removal"}) // events Paper deprecated and still fires
final class BlockActionEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    BlockActionEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        BlockCoord pos = at.pos();
        return world == null ? null : world.getBlockAt(pos.x(), pos.y(), pos.z());
    }

    private Entity entity(java.util.Optional<EntityBridge> entity) {
        return entity.map(server.objects()::entity).orElse(null);
    }

    void onTnt(TntPrime hook) {
        boolean bukkit = hook.cause().isPresent() && manager.hasListeners(TNTPrimeEvent.class);
        boolean paper =
                hook.reason().isPresent()
                        && manager.hasListeners(
                                com.destroystokyo.paper.event.block.TNTPrimeEvent.class);
        if (!bukkit && !paper) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        Entity entity = entity(hook.entity());
        if (bukkit) {
            TNTPrimeEvent event =
                    new TNTPrimeEvent(
                            block,
                            TNTPrimeEvent.PrimeCause.valueOf(hook.cause().get().name()),
                            entity,
                            hook.sourceBlock().map(this::block).orElse(null));
            manager.callEvent(event);
            if (event.isCancelled()) {
                hook.cancelled(true);
                return;
            }
        }
        if (paper) {
            var event =
                    new com.destroystokyo.paper.event.block.TNTPrimeEvent(
                            block,
                            com.destroystokyo.paper.event.block.TNTPrimeEvent.PrimeReason.valueOf(
                                    hook.reason().get().name()),
                            entity);
            manager.callEvent(event);
            hook.cancelled(event.isCancelled());
        }
    }

    void onBell(BellAction hook) {
        switch (hook.kind()) {
            case RING -> ring(hook);
            case RESONATE -> resonate(hook);
            case REVEAL -> reveal(hook);
        }
    }

    private void ring(BellAction hook) {
        if (!manager.hasListeners(BellRingEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        var event =
                new io.papermc.paper.event.block.BellRingEvent(
                        block,
                        hook.side().map(BlockActionEvents::face).orElse(BlockFace.SELF),
                        entity(hook.entity()));
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    /** The list is the plugins' to edit; an entry that is not of the game is dropped. */
    private void resonate(BellAction hook) {
        if (!manager.hasListeners(BellResonateEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        List<LivingEntity> raiders = new ArrayList<>(hook.entities().size());
        for (EntityBridge entry : hook.entities()) {
            if (server.objects().entity(entry) instanceof LivingEntity living) {
                raiders.add(living);
            }
        }
        List<LivingEntity> built = List.copyOf(raiders);
        BellResonateEvent event = new BellResonateEvent(block, raiders);
        manager.callEvent(event);
        List<LivingEntity> left = event.getResonatedEntities();
        if (left.equals(built)) {
            return;
        }
        List<EntityBridge> kept = new ArrayList<>(left.size());
        for (LivingEntity living : left) {
            if (living instanceof ErisEntity own) {
                kept.add(own.entityBridge());
            }
        }
        hook.entities(kept);
    }

    private void reveal(BellAction hook) {
        if (!manager.hasListeners(io.papermc.paper.event.block.BellRevealRaiderEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        // A mod's mob in the raiders tag that is no Raider has no place in the event.
        if (block == null || !(entity(hook.entity()) instanceof Raider raider)) {
            return;
        }
        var event = new io.papermc.paper.event.block.BellRevealRaiderEvent(block, raider);
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    private static BlockFace face(BlockSide side) {
        return BlockFace.valueOf(side.name());
    }

    void onNote(NotePlay hook) {
        if (!manager.hasListeners(NotePlayEvent.class)) {
            return;
        }
        int index = BlockDataTraits.INSTRUMENTS.indexOf(hook.instrument());
        Block block = block(hook.block());
        // A mod's instrument or note has no Bukkit constant: the event is not fired.
        if (block == null || index < 0 || hook.note() < 0 || hook.note() > 24) {
            return;
        }
        Instrument instrument = Instrument.values()[index];
        NotePlayEvent event = new NotePlayEvent(block, instrument, new Note(hook.note()));
        manager.callEvent(event);
        if (event.getInstrument() != instrument) {
            hook.instrument(BlockDataTraits.INSTRUMENTS.get(event.getInstrument().ordinal()));
        }
        hook.note(event.getNote().getId());
        hook.cancelled(event.isCancelled());
    }

    void onCanBuild(BlockCanBuild hook) {
        if (!manager.hasListeners(BlockCanBuildEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        Player player = hook.player().map(server.objects()::player).orElse(null);
        BlockCanBuildEvent event =
                new BlockCanBuildEvent(
                        block,
                        player,
                        server.blocks().data(hook.state()),
                        hook.buildable(),
                        hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND);
        manager.callEvent(event);
        hook.buildable(event.isBuildable());
    }

    void onBreakProgress(BreakProgress hook) {
        if (!manager.hasListeners(
                io.papermc.paper.event.block.BlockBreakProgressUpdateEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        Entity entity = entity(hook.entity());
        if (block == null || entity == null) {
            return;
        }
        manager.callEvent(
                new io.papermc.paper.event.block.BlockBreakProgressUpdateEvent(
                        block, hook.progress(), entity));
    }
}
