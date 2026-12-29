// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.profiledrive;

import com.destroystokyo.paper.event.profile.FillProfileEvent;
import com.destroystokyo.paper.event.profile.LookupProfileEvent;
import com.destroystokyo.paper.event.profile.PreFillProfileEvent;
import com.destroystokyo.paper.event.profile.PreLookupProfileEvent;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Answers the lookup of the name {@code answered}, gives the textures of the profile {@link
 * #FILLED} before its fill, and logs every profile event.
 */
public final class ProfileDrivePlugin extends JavaPlugin implements Listener {

    /** The id the test uses for a head whose skin the plugin provides. */
    static final UUID FILLED = UUID.fromString("00000001-0000-0002-0000-000300000004");

    private static final UUID ANSWERED = UUID.fromString("0a0b0c0d-0000-4000-8000-000000000001");

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("profiles: enabled");
    }

    @EventHandler
    public void onPreLookup(PreLookupProfileEvent event) {
        if (event.getName().equalsIgnoreCase("answered")) {
            event.setUUID(ANSWERED);
            event.setProfileProperties(
                    Set.of(new ProfileProperty("textures", "answeredskin", "answeredsig")));
        }
        log("prelookup " + event.getName(), event.isAsynchronous());
    }

    @EventHandler
    public void onLookup(LookupProfileEvent event) {
        PlayerProfile profile = event.getPlayerProfile();
        log("lookup " + profile.getName() + " " + profile.getId(), event.isAsynchronous());
    }

    @EventHandler
    public void onPreFill(PreFillProfileEvent event) {
        PlayerProfile profile = event.getPlayerProfile();
        log(
                "prefill '"
                        + profile.getName()
                        + "' "
                        + profile.getId()
                        + " textures="
                        + profile.hasProperty("textures"),
                event.isAsynchronous());
        if (FILLED.equals(profile.getId())) {
            event.setProperties(List.of(new ProfileProperty("textures", "pluginskin")));
        }
    }

    @EventHandler
    public void onFill(FillProfileEvent event) {
        String textures =
                event.getProperties().stream()
                        .filter(p -> p.getName().equals("textures"))
                        .map(ProfileProperty::getValue)
                        .findFirst()
                        .orElse("none");
        log(
                "fill '" + event.getPlayerProfile().getName() + "' " + textures,
                event.isAsynchronous());
    }

    private void log(String what, boolean asynchronous) {
        getLogger()
                .info(
                        "prof: "
                                + what
                                + " async="
                                + asynchronous
                                + " primary="
                                + Bukkit.isPrimaryThread());
    }
}
