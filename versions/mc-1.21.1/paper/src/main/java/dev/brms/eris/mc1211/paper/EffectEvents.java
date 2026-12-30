// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CloudApply;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PotionEffectChange;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;

/**
 * The potion effect and cloud events (ADR-071 track B2). Each handler checks for a listener before
 * it builds anything.
 */
final class EffectEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    EffectEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onEffect(PotionEffectChange change) {
        if (!manager.hasListeners(EntityPotionEffectEvent.class)
                || !(server.objects().entity(change.entity()) instanceof LivingEntity entity)) {
            return;
        }
        EntityPotionEffectEvent event =
                new EntityPotionEffectEvent(
                        entity,
                        change.previous().map(ErisLivingEntity::effect).orElse(null),
                        change.next().map(ErisLivingEntity::effect).orElse(null),
                        EntityPotionEffectEvent.Cause.valueOf(change.cause().name()),
                        EntityPotionEffectEvent.Action.valueOf(change.action().name()),
                        change.override());
        manager.callEvent(event);
        change.override(event.isOverride());
        change.cancelled(event.isCancelled());
    }

    void onCloud(CloudApply apply) {
        if (!manager.hasListeners(AreaEffectCloudApplyEvent.class)) {
            return;
        }
        List<LivingEntity> affected = new ArrayList<>(apply.targets().size());
        for (LivingEntityBridge target : apply.targets()) {
            if (server.objects().entity(target) instanceof LivingEntity living) {
                affected.add(living);
            }
        }
        AreaEffectCloudApplyEvent event =
                new AreaEffectCloudApplyEvent(
                        server.objects().areaEffectCloud(apply.cloud()), affected);
        manager.callEvent(event);
        apply.cancelled(event.isCancelled());
        // The list is the plugins' to edit. Who it names is kept, in the game's order; the game's
        // own filters stand, so an entity a plugin adds is not reached (known difference).
        List<UUID> kept = new ArrayList<>(event.getAffectedEntities().size());
        for (LivingEntity living : event.getAffectedEntities()) {
            kept.add(living.getUniqueId());
        }
        apply.targets(
                apply.targets().stream().filter(target -> kept.contains(target.uuid())).toList());
    }
}
