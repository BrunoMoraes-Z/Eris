// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemBreak;
import dev.brms.eris.bridge.ItemCooldown;
import dev.brms.eris.bridge.ItemDamage;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.Resurrect;
import dev.brms.eris.bridge.Riptide;
import dev.brms.eris.bridge.ShieldDisable;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.neoforged.neoforge.common.EffectCures;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The hooks of wear and totems (ADR-071 I2): {@code PlayerItemDamageEvent} and {@code
 * EntityDamageItemEvent}, {@code PlayerItemBreakEvent}, {@code PlayerItemCooldownEvent}, {@code
 * PlayerShieldDisableEvent}, {@code PlayerRiptideEvent} and {@code EntityResurrectEvent}. Machine
 * players are never asked about. A hook that fails answers as if no plugin listened.
 */
final class ErisWearHooks
        implements WearMixinSupport.Damage,
                WearMixinSupport.Break,
                WearMixinSupport.Cooldown,
                WearMixinSupport.Shield,
                WearMixinSupport.Riptide,
                WearMixinSupport.Totem {

    // The ticks of the game's own shield cooldown (Player#disableShield).
    private static final int SHIELD_TICKS = 100;

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<ItemDamage> damageHook;
    private final SimpleHookPoint<ItemBreak> breakHook;
    private final SimpleHookPoint<ItemCooldown> cooldownHook;
    private final SimpleHookPoint<ShieldDisable> shieldHook;
    private final SimpleHookPoint<Riptide> riptideHook;
    private final SimpleHookPoint<Resurrect> resurrectHook;
    private final ActivatingHookPoint<ItemDamage> damageActive;
    private final ActivatingHookPoint<ItemBreak> breakActive;
    private final ActivatingHookPoint<ItemCooldown> cooldownActive;
    private final ActivatingHookPoint<ShieldDisable> shieldActive;
    private final ActivatingHookPoint<Riptide> riptideActive;
    private final ActivatingHookPoint<Resurrect> resurrectActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Server thread only: what is being asked about (ADR-070 rule 6). Stacks and entities compare
    // by identity.
    private final Set<Object> asking = new HashSet<>();

    private record CooldownOf(ServerPlayer player, Item item) {}

    // Guarded by this.
    private boolean closed;

    ErisWearHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.damageHook = new SimpleHookPoint<>("player.itemDamage", logger);
        this.breakHook = new SimpleHookPoint<>("player.itemBreak", logger);
        this.cooldownHook = new SimpleHookPoint<>("player.cooldown", logger);
        this.shieldHook = new SimpleHookPoint<>("player.shieldDisable", logger);
        this.riptideHook = new SimpleHookPoint<>("player.riptide", logger);
        this.resurrectHook = new SimpleHookPoint<>("entity.resurrect", logger);
        this.damageActive = new ActivatingHookPoint<>(damageHook, this::sync);
        this.breakActive = new ActivatingHookPoint<>(breakHook, this::sync);
        this.cooldownActive = new ActivatingHookPoint<>(cooldownHook, this::sync);
        this.shieldActive = new ActivatingHookPoint<>(shieldHook, this::sync);
        this.riptideActive = new ActivatingHookPoint<>(riptideHook, this::sync);
        this.resurrectActive = new ActivatingHookPoint<>(resurrectHook, this::sync);
    }

    HookPoint<ItemDamage> itemDamage() {
        return damageActive;
    }

    HookPoint<ItemBreak> itemBreak() {
        return breakActive;
    }

    HookPoint<ItemCooldown> cooldown() {
        return cooldownActive;
    }

    HookPoint<ShieldDisable> shieldDisable() {
        return shieldActive;
    }

    HookPoint<Riptide> riptide() {
        return riptideActive;
    }

    HookPoint<Resurrect> resurrect() {
        return resurrectActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        WearMixinSupport.set(
                damageHook.hasSubscribers() ? this : null,
                breakHook.hasSubscribers() ? this : null,
                cooldownHook.hasSubscribers() ? this : null,
                shieldHook.hasSubscribers() ? this : null,
                riptideHook.hasSubscribers() ? this : null,
                resurrectHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        WearMixinSupport.clear(this);
    }

    /** Whether plugins hear about what this entity does. */
    private static boolean asked(LivingEntity entity) {
        return entity != null
                && !(entity instanceof FakePlayer)
                && !WearMixinSupport.gone(entity)
                && entity.level() instanceof ServerLevel level
                && level.getServer().isSameThread()
                && !PromotionGuard.active();
    }

    @Override
    public int damage(ItemStack stack, LivingEntity holder, int damage, int original) {
        try {
            if (!damageHook.hasSubscribers() || !asked(holder) || !asking.add(stack)) {
                return damage;
            }
            ItemDamage payload;
            LiveStack live;
            String type;
            try {
                live = liveStack(holder, stack);
                if (stack.getItem() instanceof TridentItem && inInventory(holder, stack)) {
                    WearMixinSupport.askedAboutHeld(stack);
                }
                type = live.typeKey();
                payload = new ItemDamage(bridge.living(holder), live, damage, original);
                damageHook.fire(payload);
            } finally {
                asking.remove(stack);
            }
            int answer = payload.cancelled() ? 0 : payload.damage();
            if ((payload.cancelled() || answer != damage)
                    && holder instanceof ServerPlayer player) {
                // As Paper: the client may have counted the damage itself.
                resync(player);
            }
            // A handler emptied or replaced the item, or kicked its holder: nothing is left to
            // damage.
            if (WearMixinSupport.gone(holder)
                    || stack.isEmpty()
                    || !stack.isDamageableItem()
                    || !type.equals(live.typeKey())) {
                return 0;
            }
            return answer;
        } catch (Throwable t) {
            failed("player.itemDamage", t);
            return damage;
        }
    }

    /** A failure to resend must not turn the plugin's answer into the game's. */
    private void resync(ServerPlayer player) {
        try {
            PluginSpawnRefusal.resync(player);
        } catch (Throwable t) {
            failed("player.itemDamage resend", t);
        }
    }

    private static boolean inInventory(LivingEntity holder, ItemStack stack) {
        if (holder instanceof ServerPlayer player) {
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                if (player.getInventory().getItem(slot) == stack) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A view of the stack's own slot in a player's inventory, else of the object itself. */
    private LiveStack liveStack(LivingEntity holder, ItemStack stack) {
        if (holder instanceof ServerPlayer player) {
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                if (player.getInventory().getItem(slot) == stack) {
                    McInventory home = (McInventory) bridge.wrap(player).inventory();
                    return McLiveStack.inPlace(bridge, home, slot, stack, stack.getItem());
                }
            }
        }
        McInventory held = McInventory.ofContainer(bridge, new SimpleContainer(stack), null);
        return McLiveStack.inPlace(bridge, held, 0, stack, stack.getItem());
    }

    @Override
    public void broke(ItemStack stack, LivingEntity holder) {
        try {
            // As Paper: a player's last item of the stack.
            if (breakHook.hasSubscribers()
                    && holder instanceof ServerPlayer player
                    && stack.getCount() == 1
                    && asked(player)) {
                breakHook.fire(
                        new ItemBreak(bridge.wrap(player), bridge.itemCodec().snapshot(stack)));
            }
        } catch (Throwable t) {
            failed("player.itemBreak", t);
        }
    }

    @Override
    public int ticks(ServerPlayer player, Item item, int ticks) {
        try {
            if (!cooldownHook.hasSubscribers() || !asked(player)) {
                return ticks;
            }
            CooldownOf key = new CooldownOf(player, item);
            if (!asking.add(key)) {
                return ticks;
            }
            ItemCooldown payload =
                    new ItemCooldown(
                            bridge.wrap(player),
                            BuiltInRegistries.ITEM.getKey(item).toString(),
                            ticks);
            try {
                cooldownHook.fire(payload);
            } finally {
                asking.remove(key);
            }
            return payload.cancelled() ? WearMixinSupport.REFUSED : payload.ticks();
        } catch (Throwable t) {
            failed("player.cooldown", t);
            return ticks;
        }
    }

    @Override
    public int ticks(Player victim, LivingEntity attacker) {
        try {
            if (!shieldHook.hasSubscribers()
                    || !(victim instanceof ServerPlayer player)
                    || !asked(player)) {
                return WearMixinSupport.NOT_ASKED;
            }
            ShieldDisable payload =
                    new ShieldDisable(bridge.wrap(player), bridge.entity(attacker), SHIELD_TICKS);
            shieldHook.fire(payload);
            return payload.cancelled() ? WearMixinSupport.REFUSED : payload.ticks();
        } catch (Throwable t) {
            failed("player.shieldDisable", t);
            return WearMixinSupport.NOT_ASKED;
        }
    }

    @Override
    public void launched(Player thrower, ItemStack trident, double x, double y, double z) {
        try {
            if (riptideHook.hasSubscribers()
                    && thrower instanceof ServerPlayer player
                    && asked(player)) {
                riptideHook.fire(
                        new Riptide(
                                bridge.wrap(player),
                                bridge.itemCodec().snapshot(trident),
                                new Vec3d(x, y, z)));
            }
        } catch (Throwable t) {
            failed("player.riptide", t);
        }
    }

    @Override
    public boolean allowed(LivingEntity entity, boolean offHand) {
        try {
            if (!resurrectHook.hasSubscribers() || !asked(entity) || !asking.add(entity)) {
                return true;
            }
            Resurrect payload = new Resurrect(bridge.living(entity), Optional.of(offHand), false);
            try {
                resurrectHook.fire(payload);
            } finally {
                asking.remove(entity);
            }
            // A kicked player keeps the totem it was saved with.
            return !payload.cancelled() && !WearMixinSupport.gone(entity);
        } catch (Throwable t) {
            failed("entity.resurrect", t);
            return true;
        }
    }

    @Override
    public boolean revived(LivingEntity entity) {
        try {
            if (!resurrectHook.hasSubscribers() || !asked(entity) || !asking.add(entity)) {
                return false;
            }
            Resurrect payload = new Resurrect(bridge.living(entity), Optional.empty(), true);
            try {
                resurrectHook.fire(payload);
            } finally {
                asking.remove(entity);
            }
            if (WearMixinSupport.gone(entity)) {
                // Saved and removed: nothing more happens to it, its death included.
                return true;
            }
            if (payload.cancelled()) {
                return false;
            }
        } catch (Throwable t) {
            failed("entity.resurrect", t);
            return false;
        }
        // What the game does with a totem, without the statistic and criterion of one (as Paper).
        entity.setHealth(1.0F);
        entity.removeEffectsCuredBy(EffectCures.PROTECTED_BY_TOTEM);
        add(entity, new MobEffectInstance(MobEffects.REGENERATION, 900, 1));
        add(entity, new MobEffectInstance(MobEffects.ABSORPTION, 100, 1));
        add(entity, new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 800, 0));
        entity.level().broadcastEntityEvent(entity, (byte) 35);
        return true;
    }

    /** An effect of the revival, with the cause the effect events report for a totem. */
    private static void add(LivingEntity entity, MobEffectInstance effect) {
        if (!EffectMixinSupport.noting()) {
            entity.addEffect(effect);
            return;
        }
        int previous =
                EffectMixinSupport.begin(dev.brms.eris.bridge.PotionEffectChange.Cause.TOTEM);
        try {
            entity.addEffect(effect);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(System.Logger.Level.ERROR, "The hook " + what + " failed; isolated", t);
        }
    }
}
