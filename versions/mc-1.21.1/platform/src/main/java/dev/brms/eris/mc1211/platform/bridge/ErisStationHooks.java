// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.AnvilDamage;
import dev.brms.eris.bridge.BeaconChoice;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.RecipePick;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.StationMixinSupport;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The hooks of the anvil, the stonecutter, the loom and the beacon (ADR-071 track I6). Only the
 * vanilla menu classes, and only real players. What the game checked before a handler ran is checked
 * again after it.
 */
final class ErisStationHooks
        implements StationMixinSupport.AnvilHandler,
                StationMixinSupport.PickHandler,
                StationMixinSupport.BeaconHandler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<AnvilDamage> anvil;
    private final SimpleHookPoint<RecipePick> pick;
    private final SimpleHookPoint<BeaconChoice> beacon;
    private final ActivatingHookPoint<AnvilDamage> anvilHook;
    private final ActivatingHookPoint<RecipePick> pickHook;
    private final ActivatingHookPoint<BeaconChoice> beaconHook;
    private final java.util.Set<String> failures = ConcurrentHashMap.newKeySet();
    private boolean closed; // guarded by this

    ErisStationHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.anvil = new SimpleHookPoint<>("inventory.anvilDamage", logger);
        this.pick = new SimpleHookPoint<>("inventory.pickRecipe", logger);
        this.beacon = new SimpleHookPoint<>("inventory.beaconChoice", logger);
        this.anvilHook = new ActivatingHookPoint<>(anvil, this::sync);
        this.pickHook = new ActivatingHookPoint<>(pick, this::sync);
        this.beaconHook = new ActivatingHookPoint<>(beacon, this::sync);
    }

    private synchronized void sync() {
        if (!closed) {
            StationMixinSupport.anvil(anvil.hasSubscribers() ? this : null);
            StationMixinSupport.pick(pick.hasSubscribers() ? this : null);
            StationMixinSupport.beacon(beacon.hasSubscribers() ? this : null);
        }
    }

    synchronized void close() {
        closed = true;
        StationMixinSupport.anvil(null);
        StationMixinSupport.pick(null);
        StationMixinSupport.beacon(null);
    }

    HookPoint<AnvilDamage> anvilHook() {
        return anvilHook;
    }

    HookPoint<RecipePick> pickHook() {
        return pickHook;
    }

    HookPoint<BeaconChoice> beaconHook() {
        return beaconHook;
    }

    @Override
    public StationMixinSupport.Damage damage(
            Player who, Level level, BlockPos pos, BlockState current, BlockState damaged) {
        StationMixinSupport.Damage games = new StationMixinSupport.Damage(false, damaged);
        AnvilDamage.State state = state(damaged);
        if (!(who instanceof ServerPlayer player)
                || player instanceof FakePlayer
                || !bridge.server().isSameThread()
                || PromotionGuard.active()
                || player.containerMenu.getClass() != AnvilMenu.class
                || state == null) {
            return games;
        }
        AnvilDamage payload = null;
        try {
            AbstractContainerMenu menu = player.containerMenu;
            OpenView view = view(player, menu);
            if (view == null) {
                return games;
            }
            payload = new AnvilDamage(bridge.wrap(player), view, state);
            anvil.fire(payload);
        } catch (Throwable t) {
            failed("anvil damage", t);
        }
        if (payload == null) {
            return games;
        }
        // A player who is gone, and a block a handler changed, leave the anvil alone.
        if (payload.cancelled() || gone(player) || level.getBlockState(pos) != current) {
            return new StationMixinSupport.Damage(true, null);
        }
        return payload.state() == state
                ? games
                : new StationMixinSupport.Damage(false, block(payload.state(), current));
    }

    private static AnvilDamage.State state(BlockState damaged) {
        if (damaged == null) {
            return AnvilDamage.State.BROKEN;
        } else if (damaged.is(Blocks.CHIPPED_ANVIL)) {
            return AnvilDamage.State.CHIPPED;
        } else if (damaged.is(Blocks.DAMAGED_ANVIL)) {
            return AnvilDamage.State.DAMAGED;
        }
        return damaged.is(Blocks.ANVIL) ? AnvilDamage.State.FULL : null;
    }

    private static BlockState block(AnvilDamage.State state, BlockState current) {
        if (state == AnvilDamage.State.BROKEN) {
            return null;
        }
        BlockState next =
                switch (state) {
                    case FULL -> Blocks.ANVIL.defaultBlockState();
                    case CHIPPED -> Blocks.CHIPPED_ANVIL.defaultBlockState();
                    default -> Blocks.DAMAGED_ANVIL.defaultBlockState();
                };
        return current.hasProperty(AnvilBlock.FACING)
                ? next.setValue(AnvilBlock.FACING, current.getValue(AnvilBlock.FACING))
                : next;
    }

    @Override
    public int pick(Player who, AbstractContainerMenu menu, int index) {
        Class<?> type = menu.getClass();
        if (!(who instanceof ServerPlayer player)
                || player instanceof FakePlayer
                || !bridge.server().isSameThread()
                || PromotionGuard.active()
                || player.containerMenu != menu
                || type != StonecutterMenu.class && type != LoomMenu.class) {
            return index;
        }
        RecipePick.Kind kind =
                type == LoomMenu.class ? RecipePick.Kind.LOOM : RecipePick.Kind.STONECUTTER;
        String picked = key(menu, index);
        if (picked == null) {
            return index; // not an offered one: the game refuses it itself
        }
        RecipePick payload = null;
        try {
            OpenView view = view(player, menu);
            if (view == null) {
                return index;
            }
            payload = new RecipePick(bridge.wrap(player), view, kind, picked);
            pick.fire(payload);
        } catch (Throwable t) {
            failed("recipe pick", t);
        }
        if (payload == null) {
            return index;
        }
        int chosen = -1;
        if (!payload.cancelled()
                && player.containerMenu == menu
                && menu.stillValid(player)
                && !gone(player)) {
            // The handler may have changed the input: the key is looked up in the list of now. A
            // key the menu does not offer leaves the player's pick.
            chosen = indexOf(menu, payload.key());
            if (chosen < 0) {
                chosen = indexOf(menu, picked);
            }
        }
        if (chosen != index && !gone(player)) {
            // The client has selected what it clicked.
            resend(player);
        }
        return chosen;
    }

    private static int indexOf(AbstractContainerMenu menu, String key) {
        int size = size(menu);
        for (int i = 0; i < size; i++) {
            if (key.equals(key(menu, i))) {
                return i;
            }
        }
        return -1;
    }

    private static int size(AbstractContainerMenu menu) {
        return menu instanceof LoomMenu loom
                ? loom.getSelectablePatterns().size()
                : ((StonecutterMenu) menu).getRecipes().size();
    }

    /** The recipe or pattern at {@code index}, or null. */
    private static String key(AbstractContainerMenu menu, int index) {
        if (index < 0 || index >= size(menu)) {
            return null;
        }
        if (menu instanceof LoomMenu loom) {
            return loom.getSelectablePatterns()
                    .get(index)
                    .unwrapKey()
                    .map(found -> found.location().toString())
                    .orElse(null);
        }
        return ((StonecutterMenu) menu).getRecipes().get(index).id().toString();
    }

    @Override
    public StationMixinSupport.Choice choose(
            BeaconMenu menu,
            Optional<Holder<MobEffect>> primary,
            Optional<Holder<MobEffect>> secondary) {
        StationMixinSupport.Choice games =
                new StationMixinSupport.Choice(primary, secondary, true);
        Player viewer = McStations.viewer(menu);
        if (!(viewer instanceof ServerPlayer player)
                || player instanceof FakePlayer
                || menu.getClass() != BeaconMenu.class
                || !bridge.server().isSameThread()
                || PromotionGuard.active()
                || player.containerMenu != menu
                || !menu.getSlot(0).hasItem()) {
            return games;
        }
        BeaconChoice payload = null;
        Optional<String> first = primary.map(ErisStationHooks::key);
        Optional<String> second = secondary.map(ErisStationHooks::key);
        try {
            BlockPos pos = menu.access.evaluate((level, at) -> at).orElse(null);
            Level level = menu.access.evaluate((found, at) -> found).orElse(null);
            if (pos == null || level == null) {
                return games;
            }
            payload =
                    new BeaconChoice(
                            bridge.wrap(player),
                            new BlockRef(
                                    level.dimension().location().toString(),
                                    new BlockCoord(pos.getX(), pos.getY(), pos.getZ())),
                            first,
                            second,
                            true);
            beacon.fire(payload);
        } catch (Throwable t) {
            failed("beacon choice", t);
        }
        if (payload == null) {
            return games;
        }
        if (payload.cancelled()
                || player.containerMenu != menu
                || !menu.stillValid(player)
                || gone(player)
                || !menu.getSlot(0).hasItem()) {
            if (!gone(player)) {
                resend(player);
            }
            return null;
        }
        return new StationMixinSupport.Choice(
                effect(payload.primary(), first, primary),
                effect(payload.secondary(), second, secondary),
                payload.consume());
    }

    private static String key(Holder<MobEffect> effect) {
        return effect.getRegisteredName();
    }

    /** The effect a plugin chose; an unknown one leaves the player's. */
    private static Optional<Holder<MobEffect>> effect(
            Optional<String> wanted,
            Optional<String> was,
            Optional<Holder<MobEffect>> games) {
        if (wanted.equals(was)) {
            return games;
        }
        if (wanted.isEmpty()) {
            return Optional.empty();
        }
        ResourceLocation key = ResourceLocation.tryParse(wanted.get());
        Optional<Holder<MobEffect>> found =
                key == null
                        ? Optional.empty()
                        : BuiltInRegistries.MOB_EFFECT.getHolder(key).map(holder -> holder);
        return found.isPresent() ? found : games;
    }

    /** A resend that throws must not turn a refusal into an acceptance. */
    private void resend(ServerPlayer player) {
        try {
            player.containerMenu.sendAllDataToRemote();
        } catch (Throwable t) {
            failed("window resend", t);
        }
    }

    private static boolean gone(ServerPlayer player) {
        return !player.isAlive() || player.hasDisconnected() || player.isRemoved();
    }

    private OpenView view(ServerPlayer player, AbstractContainerMenu menu) {
        String menuKey = ErisInventoryHooks.menuKey(menu);
        InventoryBridge top = ErisInventoryHooks.stationView(bridge, menu, menuKey);
        if (top == null) {
            return null;
        }
        String title =
                bridge.wrap(player) instanceof McPlayer known
                        ? known.openTitleFor(menu)
                        : "Container";
        return new OpenView(Optional.of(top), title, menuKey);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }
}
