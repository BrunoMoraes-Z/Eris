// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerDeath;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.DeathMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameRules;

/**
 * The death of a real player (ADR-044 section 4a): fired from {@code LivingDeathMixin} once no mod
 * can prevent the death, with the inventory still full. Nothing is dropped here but what the game's
 * own drop cannot carry: the inventory is brought into line with the plugins' answer and the game
 * then drops it as always.
 */
final class ErisPlayerDeathHook implements DeathMixinSupport.PlayerDeaths {

    static final String UNSUPPORTED =
            "A plugin asked to keep the items of a dead player or to cancel a death. Eris does not"
                    + " support that yet: the items drop as usual and no item is lost.";

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final System.Logger logger;
    private final Runnable offThread;
    private final SimpleHookPoint<PlayerDeath> hook;
    private final ActivatingHookPoint<PlayerDeath> active;
    // Main-thread only: the players whose death is being asked about.
    private final List<ServerPlayer> asking = new ArrayList<>(1);
    private final List<ServerPlayer> diedAgain = new ArrayList<>(0);
    private boolean warned;
    private boolean failureLogged;
    private final StackBuilder unbuildable;
    // Guarded by this.
    private boolean closed;

    ErisPlayerDeathHook(ErisGameBridge bridge, System.Logger logger, Runnable offThread) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.logger = logger;
        this.unbuildable = new StackBuilder(bridge, logger);
        this.offThread = offThread;
        this.hook = new SimpleHookPoint<>("entity.playerDeath", logger);
        this.active = new ActivatingHookPoint<>(hook, this::sync);
    }

    HookPoint<PlayerDeath> playerDeath() {
        return active;
    }

    private synchronized void sync() {
        if (!closed) {
            DeathMixinSupport.setPlayers(hook.hasSubscribers() ? this : null);
        }
    }

    synchronized void close() {
        closed = true;
        DeathMixinSupport.clear(this);
    }

    @Override
    public void died(ServerPlayer player, DamageSource source) {
        if (!hook.hasSubscribers()) {
            return;
        }
        // Off the server thread the inventory cannot be read safely (ADR-009).
        if (!server.isSameThread()) {
            offThread.run();
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        // A handler made the game run this death again, which drops the inventory: the outer
        // question must not put anything back.
        if (asking.contains(player)) {
            diedAgain.add(player);
            return;
        }
        // Only now: a death inside a promotion still counts as the repeat of one being asked about.
        if (PromotionGuard.active()) {
            return;
        }
        asking.add(player);
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            ask(player, level, source);
        } catch (Throwable t) {
            failed("the inventory is left as it is", t);
        } finally {
            level.captureBlockSnapshots = capturing;
            asking.remove(player);
            diedAgain.remove(player);
        }
    }

    private void ask(ServerPlayer player, ServerLevel level, DamageSource source) {
        boolean ruleOn = level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        boolean gameKeeps = ruleOn || player.isSpectator();
        Inventory inventory = player.getInventory();
        int size = inventory.getContainerSize();
        int[] listedSlots = new int[size];
        ItemStack[] originals = new ItemStack[size];
        ItemStack[] copies = new ItemStack[size];
        Item[] items = new Item[size];
        int count = 0;
        for (int slot = 0; !gameKeeps && slot < size; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && !vanishes(stack)) {
                listedSlots[count] = slot;
                originals[count] = stack;
                copies[count] = stack.copy();
                items[count] = stack.getItem();
                count++;
            }
        }
        PlayerBridge victim = bridge.wrap(player);
        McInventory home = (McInventory) victim.inventory();
        // Read from the copies: a handler may empty the inventory before it reads the list. The
        // live stack of an entry is the recorded object, whatever its slot holds by then.
        DeathDrops drops =
                new DeathDrops(
                        count,
                        index -> bridge.itemCodec().snapshot(copies[index]),
                        index ->
                                McLiveStack.inPlace(
                                        bridge,
                                        home,
                                        listedSlots[index],
                                        originals[index],
                                        items[index]));
        String damageType =
                source.typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("unknown");
        Entity killer = source.getEntity();
        Optional<EntityBridge> killerBridge =
                killer == null ? Optional.empty() : Optional.of(bridge.entity(killer));
        PlayerDeath death = new PlayerDeath(victim, damageType, killerBridge, drops, gameKeeps);
        hook.fire(death);

        int[] slots = new int[count];
        ItemStack[] wants = new ItemStack[count];
        for (int i = 0; i < count; i++) {
            slots[i] = listedSlots[i];
            if (!drops.isRemoved(i)) {
                ItemSnapshot replacement = drops.replacement(i);
                ItemStack built =
                        replacement == null ? null : unbuildable.onto(replacement, copies[i]);
                // The game's own object, as Paper's list mirrors it: a change in place counts.
                wants[i] = built == null ? originals[i] : built;
            }
        }
        List<ItemStack> added = new ArrayList<>();
        for (ItemSnapshot snapshot : drops.addedItems()) {
            ItemStack stack = unbuildable.build(snapshot);
            if (stack != null) {
                added.add(stack);
            }
        }
        List<ItemStack> itemsToKeep = new ArrayList<>();
        for (ItemSnapshot snapshot : death.itemsToKeep()) {
            ItemStack stack = unbuildable.build(snapshot);
            if (stack != null) {
                itemsToKeep.add(stack);
            }
        }
        ItemStack[] current = new ItemStack[size];
        for (int slot = 0; slot < size; slot++) {
            current[slot] = inventory.getItem(slot);
        }
        if (diedAgain.contains(player)) {
            // The second death dropped the inventory; only new stacks are left to drop.
            fall(player, added);
            return;
        }
        PlayerDeathPlan plan =
                PlayerDeathPlan.of(
                        current,
                        new PlayerDeathPlan.Answer(
                                slots,
                                wants,
                                added,
                                itemsToKeep,
                                death.cancelled(),
                                death.keepInventory()),
                        gameKeeps,
                        ruleOn,
                        ErisPlayerDeathHook::vanishes);
        for (int slot = 0; slot < size; slot++) {
            if (plan.writes()[slot] != null) {
                inventory.setItem(slot, plan.writes()[slot]);
            }
        }
        if (plan.unsupported() && !warned) {
            warned = true;
            logger.log(System.Logger.Level.WARNING, UNSUPPORTED);
        }
        fall(player, plan.falls());
    }

    private void fall(ServerPlayer player, List<ItemStack> stacks) {
        for (ItemStack stack : stacks) {
            try {
                player.drop(stack, true, false);
            } catch (Throwable t) {
                failed("a stack could not be dropped", t);
            }
        }
    }

    static boolean vanishes(ItemStack stack) {
        return EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP);
    }

    private void failed(String what, Throwable t) {
        if (!failureLogged) {
            failureLogged = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris player death hook failed, " + what + ": " + t);
        }
    }
}
