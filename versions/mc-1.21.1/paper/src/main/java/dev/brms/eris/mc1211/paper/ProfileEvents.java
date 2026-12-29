// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.profile.FillProfileEvent;
import com.destroystokyo.paper.event.profile.LookupProfileEvent;
import com.destroystokyo.paper.event.profile.PreFillProfileEvent;
import com.destroystokyo.paper.event.profile.PreLookupProfileEvent;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.brms.eris.bridge.Phase;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ProfileFill;
import dev.brms.eris.bridge.ProfileLookup;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The Bukkit profile events (ADR-070 track N). They run on the thread that makes the lookup, so
 * they are asynchronous off the server thread, as on Paper. Each handler checks for a listener
 * before it builds anything.
 */
final class ProfileEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    ProfileEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onLookup(ProfileLookup lookup) {
        if (lookup.phase() == Phase.BEFORE) {
            if (!manager.hasListeners(PreLookupProfileEvent.class)) {
                return;
            }
            PreLookupProfileEvent event = new PreLookupProfileEvent(lookup.name());
            manager.callEvent(event);
            UUID uuid = event.getUUID();
            if (uuid != null) {
                List<dev.brms.eris.bridge.ProfileProperty> properties = new ArrayList<>();
                for (ProfileProperty property : event.getProfileProperties()) {
                    // The event's set is plain: nothing has applied the profile limit to it.
                    if (properties.size() == ErisPlayerProfile.MAX_PROPERTIES) {
                        break;
                    }
                    properties.add(convert(property));
                }
                lookup.answer(Optional.of(new ProfileData(uuid, lookup.name(), properties)));
            }
        } else if (manager.hasListeners(LookupProfileEvent.class) && lookup.answer().isPresent()) {
            // The contract takes nothing back after the lookup.
            manager.callEvent(new LookupProfileEvent(mirror(lookup.answer().get())));
        }
    }

    void onFill(ProfileFill fill) {
        boolean before = fill.phase() == Phase.BEFORE;
        if (!manager.hasListeners(before ? PreFillProfileEvent.class : FillProfileEvent.class)) {
            return;
        }
        ErisPlayerProfile profile = mirror(fill.profile());
        ProfileData given = data(profile, fill.profile().uuid());
        manager.callEvent(
                before ? new PreFillProfileEvent(profile) : new FillProfileEvent(profile));
        ProfileData wanted = data(profile, fill.profile().uuid());
        // Only what a plugin changed goes back.
        if (!wanted.equals(given)) {
            fill.profile(wanted);
        }
    }

    /**
     * The game's own profile as Paper's event mirrors it: the name of a head with an id alone is
     * empty, not null.
     */
    private ErisPlayerProfile mirror(ProfileData data) {
        ErisPlayerProfile profile = server.objects().profile(data.uuid(), data.name());
        for (dev.brms.eris.bridge.ProfileProperty property : data.properties()) {
            profile.load(
                    new ProfileProperty(
                            property.name(), property.value(), property.signature().orElse(null)));
        }
        return profile;
    }

    private static ProfileData data(ErisPlayerProfile profile, UUID fallback) {
        List<dev.brms.eris.bridge.ProfileProperty> properties = new ArrayList<>();
        for (ProfileProperty property : profile.getProperties()) {
            properties.add(convert(property));
        }
        UUID id = profile.getId();
        return new ProfileData(id == null ? fallback : id, profile.getName(), properties);
    }

    private static dev.brms.eris.bridge.ProfileProperty convert(ProfileProperty property) {
        return new dev.brms.eris.bridge.ProfileProperty(
                property.getName(),
                property.getValue(),
                Optional.ofNullable(property.getSignature()));
    }
}
