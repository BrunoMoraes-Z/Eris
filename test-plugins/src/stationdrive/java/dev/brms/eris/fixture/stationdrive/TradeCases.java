// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.stationdrive;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.TradeSelectEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.view.MerchantView;

/**
 * Fixture (ADR-070 track T): {@code TradeSelectEvent}. A trader with two trades, payment given by
 * the plugin, and the joined client picks a trade on a cue. Each case prints what the event said,
 * the window and what the player holds. The merchant is read before the handler refuses, as a
 * protection plugin does (ADR-071 W1).
 */
final class TradeCases implements Listener {

    /** Ticks a cue gets: the client takes about half a second for each. */
    private static final int CUE = 30;

    private record Case(String name, List<Integer> picks, String listener) {}

    private static final List<Case> CASES =
            List.of(
                    new Case("watch", List.of(0), "watch"),
                    new Case("second", List.of(1), "watch"),
                    new Case("change", List.of(0, 1), "watch"),
                    new Case("cancel", List.of(0), "cancel"),
                    new Case("cancel-second", List.of(0, 1), "cancel-second"),
                    new Case("outside", List.of(7), "watch"),
                    new Case("closed", List.of(0), "close"),
                    new Case("taken", List.of(0), "take"),
                    new Case("given", List.of(0), "give"));

    private final StationDrivePlugin plugin;
    private final List<String> events = new ArrayList<>();
    private boolean armed;
    private Case running;

    TradeCases(StationDrivePlugin plugin) {
        this.plugin = plugin;
    }

    void arm() {
        armed = true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!armed || !event.getPlayer().getName().equals("ErisBot")) {
            return;
        }
        armed = false;
        Player player = event.getPlayer();
        plugin.later(
                20,
                () -> {
                    player.setGameMode(GameMode.SURVIVAL);
                    StationDrivePlugin.clean(player);
                    Bukkit.dispatchCommand(
                            Bukkit.getConsoleSender(),
                            "execute at ErisBot run summon minecraft:wandering_trader ~2 ~ ~"
                                    + " {NoAI:1b,NoGravity:1b,Invulnerable:1b,Offers:{Recipes:["
                                    + "{buy:{id:\"minecraft:emerald\",count:3},"
                                    + "sell:{id:\"minecraft:bread\",count:6},maxUses:16},"
                                    + "{buy:{id:\"minecraft:stick\",count:32},"
                                    + "sell:{id:\"minecraft:emerald\",count:1},maxUses:16}]}}");
                    plugin.later(10, () -> run(player, 0));
                });
    }

    private void run(Player player, int index) {
        if (index == CASES.size()) {
            player.sendMessage("wg: trades done");
            return;
        }
        Case next = CASES.get(index);
        events.clear();
        StationDrivePlugin.clean(player);
        player.getInventory().setItem(9, new ItemStack(Material.EMERALD, 20));
        player.getInventory().setItem(10, new ItemStack(Material.STICK, 40));
        Entity trader =
                player.getNearbyEntities(6, 6, 6).stream()
                        .filter(e -> e.getType() == EntityType.WANDERING_TRADER)
                        .findFirst()
                        .orElse(null);
        if (trader == null) {
            plugin.say("trade " + next.name() + " no trader");
            return;
        }
        player.sendMessage("wg: click " + trader.getEntityId());
        plugin.later(CUE, () -> pick(player, index, 0));
    }

    private void pick(Player player, int index, int at) {
        Case next = CASES.get(index);
        // A handler may have closed the window before a later pick; the case still reports.
        if (at == 0 && !(player.getOpenInventory() instanceof MerchantView)) {
            plugin.say("trade " + next.name() + " no window");
            run(player, index + 1);
            return;
        }
        if (at < next.picks().size()) {
            running = next;
            player.sendMessage("wg: trade " + next.picks().get(at));
            plugin.later(CUE, () -> pick(player, index, at + 1));
            return;
        }
        report(player, next);
        running = null;
        player.closeInventory();
        plugin.later(
                CUE,
                () -> {
                    plugin.say(
                            "trade "
                                    + next.name()
                                    + " returned "
                                    + StationDrivePlugin.holdings(player));
                    run(player, index + 1);
                });
    }

    private void report(Player player, Case next) {
        plugin.say("trade " + next.name() + " event " + events);
        String window = "closed";
        if (player.getOpenInventory() instanceof MerchantView view) {
            window = StationDrivePlugin.contents(view.getTopInventory());
        }
        plugin.say(
                "trade "
                        + next.name()
                        + " after "
                        + window
                        + " "
                        + StationDrivePlugin.holdings(player));
    }

    /** What the merchant of the event answers; index 7 has no recipe. */
    private static String merchant(TradeSelectEvent event) {
        Merchant merchant = event.getMerchant();
        String read =
                "wanderer="
                        + (merchant instanceof WanderingTrader)
                        + " same="
                        + merchant.equals(event.getInventory().getMerchant())
                        + " trading="
                        + merchant.isTrading()
                        + " trader="
                        + (merchant.getTrader() == event.getWhoClicked())
                        + " recipes="
                        + merchant.getRecipeCount();
        if (event.getIndex() < merchant.getRecipeCount()) {
            ItemStack result = merchant.getRecipe(event.getIndex()).getResult();
            read += " recipe=" + result.getType() + "x" + result.getAmount();
        }
        return read;
    }

    @EventHandler
    public void onSelect(TradeSelectEvent event) {
        if (running == null) {
            return;
        }
        MerchantInventory top = event.getInventory();
        events.add(
                "index="
                        + event.getIndex()
                        + " selected="
                        + top.getSelectedRecipeIndex()
                        + " view="
                        + event.getView().getType()
                        + " "
                        + StationDrivePlugin.contents(top)
                        + " "
                        + merchant(event));
        Player player = (Player) event.getWhoClicked();
        Inventory own = player.getInventory();
        switch (running.listener()) {
            case "cancel" -> event.setCancelled(true);
            case "cancel-second" -> event.setCancelled(event.getIndex() == 1);
            case "close" -> player.closeInventory();
            case "take" -> own.setItem(9, null);
            case "give" -> own.setItem(11, new ItemStack(Material.EMERALD, 5));
            default -> {}
        }
    }
}
