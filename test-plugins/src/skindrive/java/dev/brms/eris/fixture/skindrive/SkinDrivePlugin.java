// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.skindrive;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (M5, SkinsRestorer): prints, for every online player, the short SHA-256 of the value and
 * of the signature of the {@code textures} property of {@code Player#getPlayerProfile()}, on join
 * and whenever it changes (polled every 5 ticks, so the moment of a change is not part of the
 * output, only its order). One console line "skindrive: &lt;event&gt; &lt;name&gt;
 * textures=&lt;hash&gt; sig=&lt;hash&gt;". The fixture never calls the network and uses the public
 * Paper API only.
 *
 * <p>A test can also give a name the textures that an online-mode login would have carried, with
 * {@code premium.<name>.value} and {@code premium.<name>.signature} in the config: they are put on
 * the pre-login profile at the lowest priority, before SkinsRestorer reads it. This stands in for
 * the profile of the session server; it does not authenticate anything.
 */
public final class SkinDrivePlugin extends JavaPlugin implements Listener {

    private final Map<UUID, String> last = new HashMap<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::poll, 5L, 5L);
        say("enabled");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        String path = "premium." + event.getName() + ".";
        String value = getConfig().getString(path + "value");
        if (value != null) {
            event.getPlayerProfile()
                    .setProperty(
                            new ProfileProperty(
                                    "textures", value, getConfig().getString(path + "signature")));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        report("join", event.getPlayer(), true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        last.remove(event.getPlayer().getUniqueId());
    }

    private void poll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            report("changed", player, false);
        }
    }

    private void report(String event, Player player, boolean always) {
        String state = describe(player);
        String previous = last.put(player.getUniqueId(), state);
        if (always || !state.equals(previous)) {
            say(event + " " + player.getName() + " " + state);
        }
    }

    private static String describe(Player player) {
        PlayerProfile profile = player.getPlayerProfile();
        for (ProfileProperty property : profile.getProperties()) {
            if (property.getName().equals("textures")) {
                return "textures="
                        + hash(property.getValue())
                        + " sig="
                        + (property.getSignature() == null
                                ? "none"
                                : hash(property.getSignature()));
            }
        }
        return "textures=none sig=none";
    }

    /** The first 12 hex digits of the SHA-256 of the text; the test computes the same. */
    static String hash(String text) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void say(String text) {
        getLogger().info("skindrive: " + text);
    }
}
