// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.EntityDamage;
import dev.brms.eris.bridge.EntityInteract;
import dev.brms.eris.bridge.ExplosionBlocks;
import dev.brms.eris.bridge.PistonMove;
import dev.brms.eris.bridge.PlayerInteract;
import dev.brms.eris.bridge.SignEdit;
import dev.brms.eris.bridge.Tri;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.Vector;

/**
 * The Bukkit events behind the gameplay hooks of milestone M4. Each handler checks for a listener
 * before it builds anything. Sources: {@code CraftEventFactory.callPlayerInteractEvent} (item is
 * {@code null} for an empty hand, block is {@code null} for air clicks, the face is {@code SELF}
 * without a block) and {@code PistonBaseBlock} of Paper build 133 (verified with {@code javap}).
 *
 * <p>Known differences from Paper: {@code PlayerInteractEvent} carries no {@code clickedPosition};
 * {@code LEFT_CLICK_AIR} and {@code PHYSICAL} are not fired; the damage events carry the incoming
 * amount as the only modifier (no armor, resistance or absorption breakdown; Bukkit's {@code
 * DamageModifier} values other than {@code BASE} are computed by the API from the base, not taken
 * from the game) and {@code EntityDamageByBlockEvent} is not fired for living victims (block damage
 * arrives as an {@code EntityDamageEvent}; only {@code HangingEvents} fires it, for explosions on
 * objects); the explosion yield cannot be changed by a plugin and a cancelled explosion still
 * damages entities (as in CraftBukkit); piston events fire when the piston is told to move, before
 * the game resolves the structure again.
 */
final class GameplayEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    GameplayEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(String worldKey, int x, int y, int z) {
        ErisWorld world = server.objects().worldByKey(worldKey);
        return world == null ? null : world.getBlockAt(x, y, z);
    }

    private static BlockFace face(BlockSide side) {
        return switch (side) {
            case UP -> BlockFace.UP;
            case DOWN -> BlockFace.DOWN;
            case NORTH -> BlockFace.NORTH;
            case SOUTH -> BlockFace.SOUTH;
            case EAST -> BlockFace.EAST;
            case WEST -> BlockFace.WEST;
        };
    }

    // --- Interact ---------------------------------------------------------------------------

    void onInteract(PlayerInteract hook) {
        if (!manager.wants(PlayerInteractEvent.class, hook.vetoed())) {
            return;
        }
        Player player = server.objects().player(hook.player());
        Action action =
                switch (hook.kind()) {
                    case LEFT_CLICK_BLOCK -> Action.LEFT_CLICK_BLOCK;
                    case RIGHT_CLICK_BLOCK -> Action.RIGHT_CLICK_BLOCK;
                    case RIGHT_CLICK_AIR -> Action.RIGHT_CLICK_AIR;
                };
        boolean onBlock = hook.block().isPresent();
        Block clicked = null;
        if (onBlock) {
            BlockCoord at = hook.block().get();
            clicked = block(hook.worldKey(), at.x(), at.y(), at.z());
            if (clicked == null) {
                return;
            }
        }
        // ADR-049: the live stack of the hand. A mod-vetoed event gets a copy, so that nothing a
        // plugin writes is applied to it (ADR-028).
        org.bukkit.inventory.ItemStack item = null;
        if (!hook.item().isEmpty()) {
            item =
                    hook.vetoed()
                            ? server.items().stack(hook.item())
                            : server.objects().heldView(hook.player(), hook.offHand());
        }
        org.bukkit.Material used = item == null ? null : item.getType();
        PlayerInteractEvent event =
                new PlayerInteractEvent(
                        player,
                        action,
                        item,
                        clicked,
                        hook.face().map(GameplayEvents::face).orElse(BlockFace.SELF),
                        hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND);
        // ADR-031 Amendment B: show a mod's earlier answer, but keep Bukkit's own defaults
        // (ALLOW for a clicked block, DEFAULT for the item) when the game has no answer yet.
        if (hook.useBlockResult() != Tri.UNDEFINED) {
            event.setUseInteractedBlock(result(hook.useBlockResult()));
        }
        if (hook.useItemResult() != Tri.UNDEFINED) {
            event.setUseItemInHand(result(hook.useItemResult()));
        }
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        // In the air the game goes on to use the object the hand held before the event. A plugin
        // that changed its type through the event's stack put a new object in the slot, which the
        // result of that use would overwrite: the old item is not used.
        boolean retyped =
                hook.kind() == PlayerInteract.Kind.RIGHT_CLICK_AIR
                        && item != null
                        && item.getType() != used
                        && item.getType() != org.bukkit.Material.AIR;
        hook.useBlockResult(tri(event.useInteractedBlock()));
        hook.useItemResult(retyped ? Tri.FALSE : tri(event.useItemInHand()));
    }

    /** Bukkit's {@code Event.Result} for a bridge answer: TRUE is ALLOW, FALSE is DENY. */
    static Event.Result result(Tri answer) {
        return switch (answer) {
            case TRUE -> Event.Result.ALLOW;
            case FALSE -> Event.Result.DENY;
            case UNDEFINED -> Event.Result.DEFAULT;
        };
    }

    /** The bridge answer for Bukkit's {@code Event.Result}: ALLOW is TRUE, DENY is FALSE. */
    static Tri tri(Event.Result result) {
        return switch (result) {
            case ALLOW -> Tri.TRUE;
            case DENY -> Tri.FALSE;
            case DEFAULT -> Tri.UNDEFINED;
        };
    }

    void onInteractEntity(EntityInteract hook) {
        // The "at entity" event has a handler list of its own, as in Bukkit.
        if (!manager.wants(
                hook.at().isEmpty()
                        ? PlayerInteractEntityEvent.class
                        : PlayerInteractAtEntityEvent.class,
                hook.vetoed())) {
            return;
        }
        Player player = server.objects().player(hook.player());
        Entity target = server.objects().entity(hook.target());
        EquipmentSlot hand = hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
        PlayerInteractEntityEvent event =
                hook.at().isEmpty()
                        ? new PlayerInteractEntityEvent(player, target, hand)
                        : new PlayerInteractAtEntityEvent(
                                player,
                                target,
                                new Vector(
                                        hook.at().get().x(),
                                        hook.at().get().y(),
                                        hook.at().get().z()),
                                hand);
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        hook.cancelled(event.isCancelled());
    }

    // --- Damage -----------------------------------------------------------------------------

    /** Paper's {@code DamageCause} of a damage type key (vanilla keys; mod types are CUSTOM). */
    static DamageCause cause(String typeKey, boolean hasDamager) {
        String key = typeKey.startsWith("minecraft:") ? typeKey.substring(10) : typeKey;
        return switch (key) {
            case "player_attack", "mob_attack", "mob_attack_no_aggro", "sting" ->
                    DamageCause.ENTITY_ATTACK;
            case "arrow",
                    "trident",
                    "thrown",
                    "mob_projectile",
                    "fireball",
                    "unattributed_fireball",
                    "wither_skull",
                    "wind_charge",
                    "spit" ->
                    DamageCause.PROJECTILE;
            case "explosion", "player_explosion", "fireworks" ->
                    hasDamager ? DamageCause.ENTITY_EXPLOSION : DamageCause.BLOCK_EXPLOSION;
            case "bad_respawn_point" -> DamageCause.BLOCK_EXPLOSION;
            case "fall", "ender_pearl" -> DamageCause.FALL;
            case "in_fire", "campfire" -> DamageCause.FIRE;
            case "on_fire" -> DamageCause.FIRE_TICK;
            case "lava" -> DamageCause.LAVA;
            case "drown" -> DamageCause.DROWNING;
            case "cactus", "sweet_berry_bush", "stalagmite" -> DamageCause.CONTACT;
            case "hot_floor" -> DamageCause.HOT_FLOOR;
            case "lightning_bolt" -> DamageCause.LIGHTNING;
            case "wither" -> DamageCause.WITHER;
            case "starve" -> DamageCause.STARVATION;
            case "in_wall" -> DamageCause.SUFFOCATION;
            case "cramming" -> DamageCause.CRAMMING;
            case "out_of_world" -> DamageCause.VOID;
            case "generic_kill" -> DamageCause.KILL;
            case "magic", "indirect_magic" -> DamageCause.MAGIC;
            case "thorns" -> DamageCause.THORNS;
            case "sonic_boom" -> DamageCause.SONIC_BOOM;
            case "fly_into_wall" -> DamageCause.FLY_INTO_WALL;
            case "freeze" -> DamageCause.FREEZE;
            case "falling_block", "falling_anvil", "falling_stalactite" ->
                    DamageCause.FALLING_BLOCK;
            case "dragon_breath" -> DamageCause.DRAGON_BREATH;
            case "dry_out" -> DamageCause.DRYOUT;
            default -> DamageCause.CUSTOM;
        };
    }

    @SuppressWarnings("removal") // the DamageSource constructors need Bukkit's DamageSource builder
    void onDamage(EntityDamage hook) {
        if (!manager.wants(EntityDamageEvent.class, hook.vetoed())) {
            return;
        }
        Entity victim = server.objects().entity(hook.victim());
        EntityDamageEvent event;
        if (hook.damager().isPresent()) {
            Entity damager = server.objects().entity(hook.damager().get());
            event =
                    new EntityDamageByEntityEvent(
                            damager, victim, cause(hook.damageTypeKey(), true), hook.amount());
        } else {
            event =
                    new EntityDamageEvent(
                            victim, cause(hook.damageTypeKey(), false), hook.amount());
        }
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        hook.cancelled(event.isCancelled());
        if (!event.isCancelled()) {
            // As CraftEventFactory#callEntityDamageEvent.
            victim.setLastDamageCause(event);
        }
        if (!event.isCancelled() && event.getDamage() != hook.amount()) {
            hook.amount(event.getDamage());
        }
    }

    // --- Explosion --------------------------------------------------------------------------

    void onExplosion(ExplosionBlocks hook) {
        boolean entitySource = hook.source().isPresent();
        if (!manager.hasListeners(
                entitySource ? EntityExplodeEvent.class : BlockExplodeEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        List<Block> blocks = new ArrayList<>(hook.blocks().size());
        for (BlockCoord pos : hook.blocks()) {
            blocks.add(world.getBlockAt(pos.x(), pos.y(), pos.z()));
        }
        Location center = new Location(world, hook.x(), hook.y(), hook.z());
        List<Block> list;
        boolean cancelled;
        if (entitySource) {
            EntityExplodeEvent event =
                    new EntityExplodeEvent(
                            server.objects().entity(hook.source().get()),
                            center,
                            blocks,
                            hook.yield(),
                            org.bukkit.ExplosionResult.DESTROY);
            manager.callEvent(event);
            cancelled = event.isCancelled();
            list = event.blockList();
        } else {
            Block origin = world.getBlockAt(center);
            BlockExplodeEvent event =
                    new BlockExplodeEvent(
                            origin,
                            origin.getState(),
                            blocks,
                            hook.yield(),
                            org.bukkit.ExplosionResult.DESTROY);
            manager.callEvent(event);
            cancelled = event.isCancelled();
            list = event.blockList();
        }
        if (cancelled) {
            hook.cancelled(true);
            return;
        }
        if (list.size() != hook.blocks().size()) {
            Set<Long> kept = new HashSet<>();
            for (Block block : list) {
                kept.add(key(block.getX(), block.getY(), block.getZ()));
            }
            hook.blocks().removeIf(pos -> !kept.contains(key(pos.x(), pos.y(), pos.z())));
        }
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }

    // --- Piston -----------------------------------------------------------------------------

    void onPiston(PistonMove hook) {
        Class<? extends Event> type =
                hook.extending() ? BlockPistonExtendEvent.class : BlockPistonRetractEvent.class;
        if (!manager.wants(type, hook.vetoed())) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        Block piston =
                world.getBlockAt(hook.position().x(), hook.position().y(), hook.position().z());
        List<Block> moved = new ArrayList<>(hook.moved().size());
        for (BlockCoord pos : hook.moved()) {
            moved.add(world.getBlockAt(pos.x(), pos.y(), pos.z()));
        }
        BlockFace direction = face(hook.direction());
        org.bukkit.event.block.BlockPistonEvent event =
                hook.extending()
                        ? new BlockPistonExtendEvent(piston, moved, direction)
                        : new BlockPistonRetractEvent(piston, moved, direction);
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        hook.cancelled(event.isCancelled());
    }

    // --- Sign -------------------------------------------------------------------------------

    void onSign(SignEdit hook) {
        if (!manager.hasListeners(SignChangeEvent.class)) {
            return;
        }
        Block block =
                block(
                        hook.worldKey(),
                        hook.position().x(),
                        hook.position().y(),
                        hook.position().z());
        if (block == null) {
            return;
        }
        List<Component> lines = new ArrayList<>(4);
        for (String line : hook.lines()) {
            lines.add(Component.text(line));
        }
        SignChangeEvent event =
                new SignChangeEvent(
                        block,
                        server.objects().player(hook.player()),
                        lines,
                        hook.front() ? Side.FRONT : Side.BACK);
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        if (!event.isCancelled()) {
            var gson = net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson();
            List<String> out = new ArrayList<>(4);
            boolean changed = false;
            for (int i = 0; i < 4; i++) {
                Component line = event.line(i);
                String json = gson.serialize(line == null ? Component.empty() : line);
                out.add(json);
                changed |= !json.equals(gson.serialize(Component.text(hook.lines().get(i))));
            }
            if (changed) {
                hook.linesJson(out);
            }
        }
    }
}
