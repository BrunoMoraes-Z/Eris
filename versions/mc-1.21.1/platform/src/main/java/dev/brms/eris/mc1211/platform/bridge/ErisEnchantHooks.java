// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EnchantOffers;
import dev.brms.eris.bridge.Enchanting;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The hooks of the enchanting table (ADR-070, track E). Only the vanilla menu class: a mod's
 * subclass has its own slots and rules. The game keeps using the stacks it read before the event,
 * so a handler that moved one of them away means nothing is enchanted and nothing is taken.
 */
final class ErisEnchantHooks
        implements MenuMixinSupport.OffersHandler, MenuMixinSupport.EnchantHandler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<EnchantOffers> offers;
    private final SimpleHookPoint<Enchanting> enchant;
    private final ActivatingHookPoint<EnchantOffers> offersHook;
    private final ActivatingHookPoint<Enchanting> enchantHook;
    private final java.util.Set<String> failures = ConcurrentHashMap.newKeySet();
    private boolean asking; // server thread
    private boolean closed; // guarded by this

    ErisEnchantHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.offers = new SimpleHookPoint<>("inventory.enchantOffers", logger);
        this.enchant = new SimpleHookPoint<>("inventory.enchant", logger);
        this.offersHook = new ActivatingHookPoint<>(offers, this::sync);
        this.enchantHook = new ActivatingHookPoint<>(enchant, this::sync);
    }

    private synchronized void sync() {
        if (!closed) {
            MenuMixinSupport.offers(offers.hasSubscribers() ? this : null);
            MenuMixinSupport.enchant(enchant.hasSubscribers() ? this : null);
        }
    }

    synchronized void close() {
        closed = true;
        MenuMixinSupport.offers(null);
        MenuMixinSupport.enchant(null);
    }

    HookPoint<EnchantOffers> offersHook() {
        return offersHook;
    }

    HookPoint<Enchanting> enchantHook() {
        return enchantHook;
    }

    @Override
    public void offers(EnchantmentMenu menu) {
        try {
            offersImpl(menu);
        } catch (Throwable t) {
            failed("enchant offers", t);
        }
    }

    private void offersImpl(EnchantmentMenu menu) {
        ServerPlayer player = viewer(menu);
        ItemStack item = menu.getSlot(0).getItem();
        // The noted change may be stale by the end of the click.
        if (player == null || item.isEmpty() || !item.isEnchantable()) {
            return;
        }
        Station station = station(menu);
        if (station == null) {
            return;
        }
        Registry<Enchantment> registry = registry(player);
        IdMap<Holder<Enchantment>> ids = registry.asHolderIdMap();
        EnchantOffers.Offer[] shown = new EnchantOffers.Offer[3];
        for (int i = 0; i < 3; i++) {
            Holder<Enchantment> clue =
                    menu.enchantClue[i] < 0 ? null : ids.byId(menu.enchantClue[i]);
            if (clue != null) {
                shown[i] =
                        new EnchantOffers.Offer(
                                clue.getRegisteredName(), menu.levelClue[i], menu.costs[i]);
            }
        }
        EnchantOffers payload =
                new EnchantOffers(
                        bridge.wrap(player),
                        station.view(),
                        station.table(),
                        station.item(),
                        ((MenuMixinSupport.Bookshelves) menu).eris$bookshelves(),
                        Arrays.asList(shown));
        // Read before: a stack a handler moved away is empty afterwards and names no item.
        Item kind = item.getItem();
        offers.fire(payload);
        if (player.containerMenu != menu) {
            return; // a handler closed the window: its items are back with the player
        }
        boolean cancelled = payload.cancelled();
        // For another kind of item the game computed other offers, which stay.
        ItemStack now = menu.getSlot(0).getItem();
        if (!cancelled && (!now.is(kind) || !now.isEnchantable())) {
            return;
        }
        int[] costs = new int[3];
        int[] clues = {-1, -1, -1};
        int[] levels = {-1, -1, -1};
        for (int i = 0; i < 3; i++) {
            EnchantOffers.Offer offer = cancelled ? null : payload.offers().get(i);
            if (offer == null) {
                continue;
            }
            Holder<Enchantment> holder = holder(registry, offer.enchantmentKey());
            if (holder != null) {
                costs[i] = offer.cost();
                clues[i] = ids.getId(holder);
                levels[i] = offer.level();
            }
        }
        System.arraycopy(costs, 0, menu.costs, 0, 3);
        System.arraycopy(clues, 0, menu.enchantClue, 0, 3);
        System.arraycopy(levels, 0, menu.levelClue, 0, 3);
        menu.broadcastChanges();
    }

    @Override
    public List<EnchantmentInstance> enchant(
            EnchantmentMenu menu,
            Player player,
            int button,
            ItemStack[] stacks,
            List<EnchantmentInstance> list) {
        try {
            return enchantImpl(menu, player, button, stacks, list);
        } catch (Throwable t) {
            // What the plugins decided is unknown: nothing is enchanted or taken.
            failed("enchant", t);
            return List.of();
        }
    }

    private List<EnchantmentInstance> enchantImpl(
            EnchantmentMenu menu,
            Player clicked,
            int button,
            ItemStack[] stacks,
            List<EnchantmentInstance> list) {
        ServerPlayer player = viewer(menu);
        if (player == null || player != clicked) {
            return list;
        }
        if (asking) {
            return List.of(); // an enchant from inside the event of another
        }
        Station station = station(menu);
        if (station == null) {
            return list;
        }
        Registry<Enchantment> registry = registry(player);
        Map<String, Integer> made = new LinkedHashMap<>();
        for (EnchantmentInstance instance : list) {
            made.put(instance.enchantment.getRegisteredName(), instance.level);
        }
        int clueId = menu.enchantClue[button];
        Holder<Enchantment> clue = clueId < 0 ? null : registry.asHolderIdMap().byId(clueId);
        Enchanting payload =
                new Enchanting(
                        bridge.wrap(player),
                        station.view(),
                        station.table(),
                        station.item(),
                        button,
                        made,
                        menu.costs[button],
                        Optional.ofNullable(clue).map(Holder::getRegisteredName),
                        menu.levelClue[button]);
        // Read before: a stack a handler moved away is empty afterwards and names no item.
        Item kind = stacks[0].getItem();
        int amount = stacks[0].getCount();
        asking = true;
        try {
            enchant.fire(payload);
        } finally {
            asking = false;
        }
        if (payload.cancelled()
                || payload.levelCost() > player.experienceLevel && !player.getAbilities().instabuild
                || !stillThere(menu, player, button, stacks, kind, amount)) {
            return List.of();
        }
        if (payload.enchantments().equals(made)) {
            return list; // the game's own list, in its order
        }
        List<EnchantmentInstance> edited = new ArrayList<>();
        payload.enchantments()
                .forEach((key, level) -> {
                    Holder<Enchantment> holder = holder(registry, key);
                    if (holder != null && level != null) {
                        edited.add(new EnchantmentInstance(holder, level));
                    }
                });
        return edited;
    }

    /**
     * Whether the item and the lapis can still be used up, and puts the stacks the slots hold now
     * into {@code stacks}: an edited item written back as another object, or other lapis (a plugin
     * that refills it), count the same.
     */
    private static boolean stillThere(
            EnchantmentMenu menu,
            ServerPlayer player,
            int button,
            ItemStack[] stacks,
            Item kind,
            int amount) {
        if (player.containerMenu != menu || !player.isAlive() || player.hasDisconnected()) {
            return false;
        }
        ItemStack item = menu.getSlot(0).getItem();
        if (item.isEmpty()
                || item != stacks[0]
                        && !(item.is(kind) && item.getCount() == amount && item.isEnchantable())) {
            return false;
        }
        ItemStack lapis = menu.getSlot(1).getItem();
        boolean pays =
                (lapis == stacks[1] || lapis.is(Items.LAPIS_LAZULI))
                        && lapis.getCount() >= button + 1;
        if (!pays && !player.hasInfiniteMaterials()) {
            return false;
        }
        stacks[0] = item;
        stacks[1] = lapis;
        return true;
    }

    private record Station(OpenView view, BlockRef table, LiveStack item) {}

    private Station station(EnchantmentMenu menu) {
        ServerPlayer player = viewer(menu);
        String menuKey = ErisInventoryHooks.menuKey(menu);
        InventoryBridge top = ErisInventoryHooks.stationView(bridge, menu, menuKey);
        LocationRecord at = McStations.location(menu).orElse(null);
        if (top == null || at == null) {
            return null;
        }
        // The game's own object, not the copy a station view hands out: an edit through the event
        // must reach the stack the game is about to enchant.
        ItemStack stack = menu.getSlot(0).getItem();
        LiveStack item = McLiveStack.inPlace(bridge, (McInventory) top, 0, stack, stack.getItem());
        String title =
                bridge.wrap(player) instanceof McPlayer known
                        ? known.openTitleFor(menu)
                        : "Container";
        return new Station(
                new OpenView(Optional.of(top), title, menuKey),
                new BlockRef(
                        at.worldKey(), new BlockCoord((int) at.x(), (int) at.y(), (int) at.z())),
                item);
    }

    /** The real player of an exact vanilla table on the server thread, or null. */
    private ServerPlayer viewer(EnchantmentMenu menu) {
        if (menu.getClass() != EnchantmentMenu.class || !bridge.server().isSameThread()) {
            return null;
        }
        return McStations.viewer(menu) instanceof ServerPlayer player
                        && !(player instanceof FakePlayer)
                        && player.containerMenu == menu
                ? player
                : null;
    }

    private static Registry<Enchantment> registry(ServerPlayer player) {
        return player.level().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
    }

    private static Holder<Enchantment> holder(Registry<Enchantment> registry, String key) {
        ResourceLocation id = ResourceLocation.tryParse(key);
        return id == null ? null : registry.getHolder(id).orElse(null);
    }

    private void failed(String hook, Throwable t) {
        if (failures.add(hook)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + hook + " hook failed and was skipped (the game goes on): " + t);
        }
    }
}
