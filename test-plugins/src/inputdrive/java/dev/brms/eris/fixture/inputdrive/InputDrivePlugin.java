// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.inputdrive;

import com.destroystokyo.paper.ClientOption;
import com.destroystokyo.paper.event.player.PlayerClientOptionsChangeEvent;
import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import java.util.HashSet;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDamageAbortEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerChangedMainHandEvent;
import org.bukkit.event.player.PlayerLocaleChangeEvent;
import org.bukkit.event.player.PlayerRecipeBookSettingsChangeEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Logs the player input events and refuses the toggles and swings the player asked it to refuse
 * with {@code /idrive refuse <what>}.
 */
@SuppressWarnings("deprecation") // the main hand event
public final class InputDrivePlugin extends JavaPlugin implements Listener {

    private final Set<String> refused = new HashSet<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("inputdrive: enabled");
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        log("sneak " + event.isSneaking() + " was=" + event.getPlayer().isSneaking());
        event.setCancelled(refused.contains("sneak"));
    }

    @EventHandler
    public void onSprint(PlayerToggleSprintEvent event) {
        log("sprint " + event.isSprinting());
        event.setCancelled(refused.contains("sprint"));
    }

    @EventHandler
    public void onFlight(PlayerToggleFlightEvent event) {
        log("flight " + event.isFlying() + " was=" + event.getPlayer().isFlying());
        event.setCancelled(refused.contains("flight"));
    }

    @EventHandler
    public void onSwing(PlayerArmSwingEvent event) {
        log("swing " + event.getHand() + " " + event.getAnimationType());
        event.setCancelled(refused.contains("swing"));
    }

    // After onSwing: the two share a handler list, and equal priorities have no fixed order.
    @EventHandler(priority = EventPriority.HIGH)
    public void onAnimation(PlayerAnimationEvent event) {
        log("animation " + event.getAnimationType() + " " + event.getClass().getSimpleName());
    }

    @EventHandler
    public void onOptions(PlayerClientOptionsChangeEvent event) {
        Player player = event.getPlayer();
        log(
                "options locale="
                        + event.getLocale()
                        + " distance="
                        + event.getViewDistance()
                        + " chat="
                        + event.getChatVisibility()
                        + " colors="
                        + event.hasChatColorsEnabled()
                        + " skin="
                        + event.getSkinParts().getRaw()
                        + " hand="
                        + event.getMainHand()
                        + " listed="
                        + event.allowsServerListings()
                        + " filtering="
                        + event.hasTextFilteringEnabled()
                        + " changed="
                        + event.hasLocaleChanged()
                        + event.hasViewDistanceChanged()
                        + event.hasChatVisibilityChanged()
                        + event.hasChatColorsEnabledChanged()
                        + event.hasSkinPartsChanged()
                        + event.hasMainHandChanged()
                        + event.hasAllowServerListingsChanged()
                        + event.hasTextFilteringChanged()
                        + " before="
                        + player.getClientOption(ClientOption.VIEW_DISTANCE)
                        + "/"
                        + player.getClientOption(ClientOption.MAIN_HAND));
    }

    @EventHandler
    public void onHand(PlayerChangedMainHandEvent event) {
        log("hand " + event.getMainHand() + " player=" + event.getPlayer().getMainHand());
    }

    @EventHandler
    public void onLocale(PlayerLocaleChangeEvent event) {
        log("locale " + event.getLocale() + (event.getPlayer().isOnline() ? "" : " at login"));
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent event) {
        log("pack " + event.getStatus() + " " + event.getID());
    }

    @EventHandler
    public void onRecipeBook(PlayerRecipeBookSettingsChangeEvent event) {
        log(
                "book "
                        + event.getRecipeBookType()
                        + " open="
                        + event.isOpen()
                        + " filtering="
                        + event.isFiltering());
    }

    @EventHandler
    public void onUnknown(PlayerUseUnknownEntityEvent event) {
        log(
                "unknown "
                        + event.getEntityId()
                        + " attack="
                        + event.isAttack()
                        + " hand="
                        + event.getHand()
                        + " at="
                        + event.getClickedRelativePosition()
                        + " sneaking="
                        + event.getPlayer().isSneaking());
    }

    @EventHandler
    public void onAbort(BlockDamageAbortEvent event) {
        log(
                "abort "
                        + event.getBlock().getType()
                        + " "
                        + event.getBlock().getX()
                        + ","
                        + event.getBlock().getY()
                        + ","
                        + event.getBlock().getZ()
                        + " item="
                        + event.getItemInHand().getType());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            return true;
        }
        String name = player.getName();
        switch (args[0]) {
            case "setup" -> {
                // The mining step needs a block that does not break at the first hit.
                console("gamemode survival " + name);
                console("fill -3 199 -3 3 199 3 minecraft:stone");
                console("tp " + name + " 0.5 200 0.5 0 0");
                console("give " + name + " minecraft:stick");
            }
            case "creative" -> console("gamemode creative " + name);
            case "boat" -> {
                console("summon minecraft:boat 0.5 200 2.5 {Tags:[\"idrive\"]}");
                console("ride " + name + " mount @e[tag=idrive,limit=1]");
            }
            case "refuse" -> refused.add(args[1]);
            case "allow" -> refused.remove(args[1]);
            case "state" ->
                    log(
                            "state "
                                    + args[1]
                                    + " sneak="
                                    + player.isSneaking()
                                    + " flying="
                                    + player.isFlying()
                                    + " riding="
                                    + player.isInsideVehicle());
            default -> {}
        }
        return true;
    }

    private void console(String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private void log(String line) {
        getLogger().info("inputdrive: " + line);
    }
}
