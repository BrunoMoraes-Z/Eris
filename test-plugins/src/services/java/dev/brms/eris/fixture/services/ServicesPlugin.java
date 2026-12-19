// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.services;

import java.util.ArrayList;
import java.util.List;
import me.clip.placeholderapi.PlaceholderAPI;
import net.milkbowl.vault.chat.Chat;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: registers an economy provider and a PlaceholderAPI expansion, then reports what Vault's
 * Permission, Chat and Economy lookups and PlaceholderAPI answer, one console line per fact. Run
 * unchanged on Paper and on Eris, the two outputs must be equal.
 */
public final class ServicesPlugin extends JavaPlugin implements Listener, CommandExecutor {

    @Override
    public void onEnable() {
        getServer()
                .getServicesManager()
                .register(Economy.class, new FixtureEconomy(), this, ServicePriority.Normal);
        boolean registered = new FixtureExpansion().register();
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("svcdump").setExecutor(this);
        say("enabled expansion=" + registered);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        dump();
        return true;
    }

    @EventHandler
    @SuppressWarnings("deprecation")
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        say(
                "join "
                        + player.getName()
                        + " use="
                        + player.hasPermission("erisfx.use")
                        + " admin="
                        + player.hasPermission("erisfx.admin")
                        + " none="
                        + player.hasPermission("erisfx.none")
                        + " unknown="
                        + player.hasPermission("erisfx.unknown")
                        + " set="
                        + player.isPermissionSet("erisfx.use")
                        + " op="
                        + player.isOp());
        Permission vault = provider(Permission.class);
        if (vault != null) {
            say(
                    "join vault-perm "
                            + player.getName()
                            + " use="
                            + vault.has(player, "erisfx.use")
                            + " admin="
                            + vault.has(player, "erisfx.admin"));
        }
        say(
                "join papi "
                        + PlaceholderAPI.setPlaceholders(
                                player, "%erisfx_name%/%erisfx_online%/%erisfx_op%"));
        player.sendMessage("ErisServices says hi " + player.getName());
    }

    @SuppressWarnings("deprecation")
    private void dump() {
        Economy economy = provider(Economy.class);
        say(
                "economy="
                        + (economy == null ? "none" : economy.getName())
                        + " banks="
                        + (economy != null && economy.hasBankSupport())
                        + " format="
                        + (economy == null ? "-" : economy.format(12.5)));
        OfflinePlayer erisBot = Bukkit.getOfflinePlayer("ErisBot");
        say(
                "offline ErisBot uuid="
                        + erisBot.getUniqueId()
                        + " name="
                        + erisBot.getName()
                        + " online="
                        + erisBot.isOnline()
                        + " op="
                        + erisBot.isOp()
                        + " banned="
                        + erisBot.isBanned()
                        + " whitelisted="
                        + erisBot.isWhitelisted());
        if (economy != null) {
            boolean created = economy.createPlayerAccount(erisBot);
            var response = economy.depositPlayer(erisBot, 50.0);
            say(
                    "economy-flow created="
                            + created
                            + " deposit="
                            + response.transactionSuccess()
                            + " balance="
                            + economy.getBalance(erisBot)
                            + " has150="
                            + economy.has(erisBot, 150.0)
                            + " has151="
                            + economy.has(erisBot, 151.0));
        }
        Permission permission = provider(Permission.class);
        say(
                "permission="
                        + (permission == null ? "none" : permission.getName())
                        + " groups="
                        + (permission == null ? "-" : permission.hasGroupSupport()));
        Chat chat = provider(Chat.class);
        say("chat=" + (chat == null ? "none" : chat.getName()));
        List<String> services = new ArrayList<>();
        Bukkit.getServicesManager()
                .getKnownServices()
                .forEach(c -> services.add(c.getSimpleName()));
        java.util.Collections.sort(services);
        say("services=" + services);
        say(
                "papi "
                        + PlaceholderAPI.setPlaceholders(
                                erisBot,
                                "%erisfx_name%|%erisfx_online%|%erisfx_max%|%erisfx_motd%|%erisfx_plugins%|%erisfx_played%|%nosuch_value%"));
        say(
                "papi-registered="
                        + me.clip.placeholderapi.PlaceholderAPIPlugin.getInstance()
                                .getLocalExpansionManager()
                                .findExpansionByIdentifier("erisfx")
                                .isPresent());
        say("server " + Bukkit.getMaxPlayers() + " " + Bukkit.getOnlinePlayers().size());
        say("end");
    }

    private <T> T provider(Class<T> service) {
        RegisteredServiceProvider<T> registration =
                getServer().getServicesManager().getRegistration(service);
        return registration == null ? null : registration.getProvider();
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("svc: " + text);
    }
}
