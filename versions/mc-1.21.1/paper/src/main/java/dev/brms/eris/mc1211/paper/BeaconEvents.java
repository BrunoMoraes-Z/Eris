// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BeaconEffect;
import dev.brms.eris.bridge.BeaconToggle;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LockCheck;
import dev.brms.eris.bridge.LockSound;
import dev.brms.eris.bridge.Tri;
import io.papermc.paper.event.block.BeaconActivatedEvent;
import io.papermc.paper.event.block.BeaconDeactivatedEvent;
import io.papermc.paper.event.block.BlockLockCheckEvent;
import java.util.Optional;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.block.Block;
import org.bukkit.event.Event;

/**
 * {@code BeaconActivatedEvent}, {@code BeaconDeactivatedEvent}, {@code BeaconEffectEvent} and
 * {@code BlockLockCheckEvent} (ADR-071 track E6). Each handler checks for a listener before it
 * builds anything.
 */
final class BeaconEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    BeaconEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        BlockCoord pos = at.pos();
        return world == null ? null : world.getBlockAt(pos.x(), pos.y(), pos.z());
    }

    void onToggle(BeaconToggle toggle) {
        boolean on = toggle.kind() == BeaconToggle.Kind.ON;
        if (!manager.hasListeners(on ? BeaconActivatedEvent.class : BeaconDeactivatedEvent.class)) {
            return;
        }
        Block block = block(toggle.block());
        if (block != null) {
            manager.callEvent(
                    on ? new BeaconActivatedEvent(block) : new BeaconDeactivatedEvent(block));
        }
    }

    void onEffect(BeaconEffect hook) {
        if (!manager.hasListeners(com.destroystokyo.paper.event.block.BeaconEffectEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        var event =
                new com.destroystokyo.paper.event.block.BeaconEffectEvent(
                        block,
                        ErisLivingEntity.effect(hook.effect()),
                        server.objects().player(hook.player()),
                        hook.primary());
        EffectInfo built = ErisLivingEntity.info(event.getEffect());
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        EffectInfo left = ErisLivingEntity.info(event.getEffect());
        if (!left.equals(built)) {
            hook.effect(left);
        }
    }

    void onLockCheck(LockCheck hook) {
        if (!manager.hasListeners(BlockLockCheckEvent.class)) {
            return;
        }
        Block block = block(hook.block());
        if (block == null) {
            return;
        }
        Component message =
                hook.messageJson().map(GsonComponentSerializer.gson()::deserialize).orElse(null);
        Sound sound = hook.sound().map(BeaconEvents::adventure).orElse(null);
        BlockLockCheckEvent event =
                new BlockLockCheckEvent(
                        block, server.objects().player(hook.player()), message, sound);
        manager.callEvent(event);
        if (event.getResult() == Event.Result.ALLOW) {
            hook.result(Tri.TRUE);
        } else if (event.getResult() == Event.Result.DENY) {
            hook.result(Tri.FALSE);
        }
        if (event.isUsingCustomKeyItemStack()) {
            ItemSnapshot key = server.items().snapshotOf(event.getKeyItem());
            hook.keyItem(Optional.of(key));
        }
        Component left = event.getLockedMessage();
        if (left != message) {
            hook.messageJson(
                    Optional.ofNullable(left).map(GsonComponentSerializer.gson()::serialize));
        }
        Sound heard = event.getLockedSound();
        if (heard != sound) {
            hook.sound(Optional.ofNullable(heard).map(BeaconEvents::record));
        }
    }

    /** The bridge carries the game's names of the sound sources; adventure's lack two plurals. */
    private static Sound adventure(LockSound sound) {
        String name = sound.source();
        Sound.Source source =
                name.equals("BLOCKS")
                        ? Sound.Source.BLOCK
                        : name.equals("PLAYERS")
                                ? Sound.Source.PLAYER
                                : name.equals("RECORDS")
                                        ? Sound.Source.RECORD
                                        : Sound.Source.valueOf(name);
        return Sound.sound(Key.key(sound.key()), source, sound.volume(), sound.pitch());
    }

    private static LockSound record(Sound sound) {
        Sound.Source source = sound.source();
        String name =
                source == Sound.Source.BLOCK
                        ? "BLOCKS"
                        : source == Sound.Source.PLAYER
                                ? "PLAYERS"
                                : source == Sound.Source.RECORD ? "RECORDS" : source.name();
        return new LockSound(sound.name().asString(), name, sound.volume(), sound.pitch());
    }
}
