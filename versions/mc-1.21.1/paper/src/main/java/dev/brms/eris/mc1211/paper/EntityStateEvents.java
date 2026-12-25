// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.entity.EntityZapEvent;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.CreeperPower;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityCombust;
import dev.brms.eris.bridge.EntityConversion;
import dev.brms.eris.bridge.EntityTame;
import dev.brms.eris.bridge.EntityTarget;
import java.util.List;
import java.util.Optional;
import org.bukkit.block.Block;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Pig;
import org.bukkit.entity.PigZombie;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreeperPowerEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.PigZapEvent;

/**
 * The Bukkit events of the entity state hooks (ADR-050, ADR-052). Each handler checks for a
 * listener before it builds anything.
 */
final class EntityStateEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    EntityStateEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onCombust(EntityCombust combust) {
        // The two subclasses use the handler list of EntityCombustEvent.
        if (!manager.hasListeners(EntityCombustEvent.class)) {
            return;
        }
        Entity entity = server.objects().entity(combust.entity());
        float seconds = combust.seconds();
        EntityCombustEvent event =
                switch (combust.source()) {
                    case PLAIN -> new EntityCombustEvent(entity, seconds);
                    case BLOCK ->
                            new EntityCombustByBlockEvent(
                                    combust.block().map(this::block).orElse(null), entity, seconds);
                    case ENTITY ->
                            new EntityCombustByEntityEvent(
                                    server.objects().entity(combust.combuster().orElseThrow()),
                                    entity,
                                    seconds);
                };
        manager.callEvent(event);
        combust.cancelled(event.isCancelled());
        combust.seconds(event.getDuration());
    }

    private Block block(BlockRef ref) {
        ErisWorld world = server.objects().worldByKey(ref.worldKey());
        return world == null ? null : world.getBlockAt(ref.pos().x(), ref.pos().y(), ref.pos().z());
    }

    void onTame(EntityTame tame) {
        if (!manager.hasListeners(EntityTameEvent.class)
                || !(server.objects().entity(tame.animal()) instanceof LivingEntity animal)) {
            return;
        }
        EntityTameEvent event = new EntityTameEvent(animal, server.objects().player(tame.player()));
        manager.callEvent(event);
        tame.cancelled(event.isCancelled());
    }

    /**
     * Paper's order for lightning: {@code PigZapEvent} alone for a pig, else {@code
     * EntityZapEvent}, then {@code EntityTransformEvent} if that was allowed.
     */
    void onConvert(EntityConversion conversion) {
        EntityBridge replacement = conversion.replacement();
        boolean lightning = conversion.reason() == EntityConversion.Reason.LIGHTNING;
        if (lightning && "minecraft:zombified_piglin".equals(replacement.typeKey())) {
            zapPig(conversion);
            return;
        }
        boolean zap =
                lightning
                        && conversion.bolt().isPresent()
                        && manager.hasListeners(EntityZapEvent.class);
        boolean transform = manager.hasListeners(EntityTransformEvent.class);
        if (!zap && !transform) {
            return;
        }
        Entity original = server.objects().entity(conversion.original());
        Entity result = server.objects().entity(replacement);
        if (zap) {
            EntityZapEvent event = new EntityZapEvent(original, bolt(conversion), result);
            manager.callEvent(event);
            if (event.isCancelled()) {
                refuse(conversion, result);
                return;
            }
        }
        if (transform) {
            EntityTransformEvent event =
                    new EntityTransformEvent(
                            original,
                            List.of(result),
                            EntityTransformEvent.TransformReason.valueOf(
                                    conversion.reason().name()));
            manager.callEvent(event);
            if (event.isCancelled()) {
                refuse(conversion, result);
            }
        }
    }

    private void zapPig(EntityConversion conversion) {
        if (!manager.hasListeners(PigZapEvent.class) || conversion.bolt().isEmpty()) {
            return;
        }
        Pig pig = server.objects().typedEntity(conversion.original(), Pig.class, "minecraft:pig");
        PigZombie zombie =
                server.objects()
                        .typedEntity(
                                conversion.replacement(),
                                PigZombie.class,
                                "minecraft:zombified_piglin");
        if (pig == null || zombie == null) {
            return;
        }
        PigZapEvent event = new PigZapEvent(pig, bolt(conversion), zombie);
        manager.callEvent(event);
        if (event.isCancelled()) {
            refuse(conversion, zombie);
        }
    }

    private LightningStrike bolt(EntityConversion conversion) {
        return (LightningStrike) server.objects().entity(conversion.bolt().orElseThrow());
    }

    /** The replacement never enters the world: its wrapper answers {@code isValid()} false. */
    private static void refuse(EntityConversion conversion, Entity replacement) {
        conversion.cancelled(true);
        if (replacement instanceof ErisEntity refused) {
            refused.notAdded();
        }
    }

    /** ADR-052. The subclass uses the handler list of {@code EntityTargetEvent}. */
    void onTarget(EntityTarget target) {
        if (!manager.hasListeners(EntityTargetEvent.class)) {
            return;
        }
        Entity entity = server.objects().entity(target.entity());
        EntityBridge given = target.target().orElse(null);
        LivingEntity wanted =
                given != null && server.objects().entity(given) instanceof LivingEntity living
                        ? living
                        : null;
        EntityTargetLivingEntityEvent event =
                new EntityTargetLivingEntityEvent(
                        entity,
                        wanted,
                        EntityTargetEvent.TargetReason.valueOf(target.reason().name()));
        manager.callEvent(event);
        target.cancelled(event.isCancelled());
        // Wrappers differ (CraftBukkit facade), so the bridge entities are compared: an untouched
        // event must never rewrite a mod's choice.
        Entity after = event.getTarget();
        if (after == null) {
            if (wanted != null) {
                target.target(Optional.empty());
            }
            return;
        }
        EntityBridge named = bridgeOf(after);
        if (named != null && (given == null || !named.uuid().equals(given.uuid()))) {
            target.target(Optional.of(named));
        }
    }

    /** Null for an entity that is none of this server's. */
    private EntityBridge bridgeOf(Entity entity) {
        if (entity instanceof Player player) {
            return server.objects().bridgeOf(player);
        }
        return entity instanceof ErisEntity own ? own.entityBridge() : null;
    }

    void onCreeperPower(CreeperPower power) {
        if (!manager.hasListeners(CreeperPowerEvent.class)) {
            return;
        }
        Creeper creeper =
                server.objects().typedEntity(power.creeper(), Creeper.class, "minecraft:creeper");
        if (creeper == null) {
            return;
        }
        CreeperPowerEvent event =
                new CreeperPowerEvent(
                        creeper,
                        (LightningStrike) server.objects().entity(power.bolt()),
                        CreeperPowerEvent.PowerCause.LIGHTNING);
        manager.callEvent(event);
        power.cancelled(event.isCancelled());
    }
}
