// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EnterBlock;
import dev.brms.eris.bridge.EnterLove;
import dev.brms.eris.bridge.EntityBreed;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDye;
import dev.brms.eris.bridge.EntitySit;
import dev.brms.eris.bridge.FertilizeEgg;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PetDeathMessage;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.SheepRegrow;
import io.papermc.paper.event.entity.EntityDyeEvent;
import io.papermc.paper.event.entity.EntityFertilizeEggEvent;
import io.papermc.paper.event.entity.EntityToggleSitEvent;
import io.papermc.paper.event.entity.TameableDeathMessageEvent;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.DyeColor;
import org.bukkit.block.Block;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Tameable;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityEnterBlockEvent;
import org.bukkit.event.entity.EntityEnterLoveModeEvent;
import org.bukkit.event.entity.SheepDyeWoolEvent;
import org.bukkit.event.entity.SheepRegrowWoolEvent;
import org.bukkit.inventory.ItemStack;

/**
 * The Bukkit events of animals (ADR-071 track E1). Each handler checks for a listener before it
 * builds anything, and writes back only what a plugin changed. The constructor arguments are those
 * of Paper build 133 (verified with {@code javap}). An event whose constructor needs a type the
 * entity does not have is not raised.
 */
final class AnimalEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    AnimalEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private LivingEntity living(LivingEntityBridge entity) {
        return entity instanceof PlayerBridge player
                ? server.objects().player(player)
                : server.objects().entity(entity) instanceof LivingEntity living ? living : null;
    }

    private ItemStack stack(Optional<ItemSnapshot> item) {
        return item.map(server.items()::stack).orElse(null);
    }

    void onBreed(EntityBreed hook) {
        if (!manager.hasListeners(EntityBreedEvent.class)) {
            return;
        }
        LivingEntity child = living(hook.child());
        LivingEntity mother = living(hook.mother());
        LivingEntity father = living(hook.father());
        if (child == null || mother == null || father == null) {
            return;
        }
        EntityBreedEvent event =
                new EntityBreedEvent(
                        child,
                        mother,
                        father,
                        hook.breeder().map(this::living).orElse(null),
                        stack(hook.item()),
                        hook.experience());
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
        hook.experience(event.getExperience());
    }

    void onLove(EnterLove hook) {
        if (!manager.hasListeners(EntityEnterLoveModeEvent.class)
                || !(living(hook.animal()) instanceof Animals animal)) {
            return;
        }
        EntityEnterLoveModeEvent event =
                new EntityEnterLoveModeEvent(
                        animal,
                        hook.player().map(server.objects()::player).orElse(null),
                        hook.ticks());
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
        hook.ticks(event.getTicksInLove());
    }

    void onFertilize(FertilizeEgg hook) {
        if (!manager.hasListeners(EntityFertilizeEggEvent.class)) {
            return;
        }
        LivingEntity mother = living(hook.mother());
        LivingEntity father = living(hook.father());
        if (mother == null || father == null) {
            return;
        }
        EntityFertilizeEggEvent event =
                new EntityFertilizeEggEvent(
                        mother,
                        father,
                        hook.breeder().map(server.objects()::player).orElse(null),
                        stack(hook.item()),
                        hook.experience());
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
        hook.experience(event.getExperience());
    }

    /**
     * A collar's dye is an {@code EntityDyeEvent}, a fleece's the {@code SheepDyeWoolEvent} that
     * extends it: one event each, which listeners of the parent hear too.
     */
    void onDye(EntityDye hook) {
        // The subclass shares the parent's handler list, so this covers a listener of either.
        if (!manager.hasListeners(EntityDyeEvent.class)) {
            return;
        }
        Entity entity = server.objects().entity(hook.entity());
        Player player = hook.player().map(server.objects()::player).orElse(null);
        DyeColor color = color(hook.color());
        if (color == null) {
            // A mod's colour has no Bukkit constant: there is no event to raise.
            return;
        }
        EntityDyeEvent event;
        if (entity instanceof Tameable) {
            event = new EntityDyeEvent(entity, color, player);
        } else {
            Sheep sheep = sheep(hook.entity());
            if (sheep == null) {
                return;
            }
            event = new SheepDyeWoolEvent(sheep, color, player);
        }
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
        if (event.getColor() != color && event.getColor() != null) {
            hook.color(event.getColor().name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    private static DyeColor color(String name) {
        for (DyeColor color : DyeColor.values()) {
            if (color.name().equalsIgnoreCase(name)) {
                return color;
            }
        }
        return null;
    }

    private Sheep sheep(EntityBridge entity) {
        return server.objects().typedEntity(entity, Sheep.class, "minecraft:sheep");
    }

    void onRegrow(SheepRegrow hook) {
        if (!manager.hasListeners(SheepRegrowWoolEvent.class)) {
            return;
        }
        Sheep sheep = sheep(hook.sheep());
        if (sheep == null) {
            return;
        }
        SheepRegrowWoolEvent event = new SheepRegrowWoolEvent(sheep);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onSit(EntitySit hook) {
        if (!manager.hasListeners(EntityToggleSitEvent.class)) {
            return;
        }
        EntityToggleSitEvent event =
                new EntityToggleSitEvent(server.objects().entity(hook.entity()), hook.sitting());
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onPetDeath(PetDeathMessage hook) {
        if (!manager.hasListeners(TameableDeathMessageEvent.class)
                || !(server.objects().entity(hook.pet()) instanceof Tameable pet)) {
            return;
        }
        Component message = GsonComponentSerializer.gson().deserialize(hook.messageJson());
        TameableDeathMessageEvent event = new TameableDeathMessageEvent(pet, message);
        manager.callEvent(event);
        // No message is none to send; an empty one is sent, as the game sends it.
        if (event.isCancelled() || event.deathMessage() == null) {
            hook.cancelled(true);
            return;
        }
        if (!message.equals(event.deathMessage())) {
            hook.messageJson(GsonComponentSerializer.gson().serialize(event.deathMessage()));
        }
    }

    void onEnterBlock(EnterBlock hook) {
        if (!manager.hasListeners(EntityEnterBlockEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.block().worldKey());
        if (world == null) {
            return;
        }
        Block block =
                world.getBlockAt(
                        hook.block().pos().x(), hook.block().pos().y(), hook.block().pos().z());
        EntityEnterBlockEvent event =
                new EntityEnterBlockEvent(server.objects().entity(hook.entity()), block);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }
}
