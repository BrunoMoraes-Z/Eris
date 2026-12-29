// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.ProfileLookupCallback;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.yggdrasil.ProfileResult;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.Phase;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ProfileFill;
import dev.brms.eris.bridge.ProfileHooks;
import dev.brms.eris.bridge.ProfileLookup;
import dev.brms.eris.bridge.ProfileProperty;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.ProfileMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.util.StringUtil;

/**
 * Profile hooks (ADR-070 track N), fired on the thread that makes the lookup (ADR-009 Amendment H),
 * so there is no state besides the hook points. A failure of the hook machinery lets the lookup go
 * on unchanged, and a request is never sent twice. authlib's objects can come from its caches, so
 * they are copied, and only when a plugin changed something.
 */
final class ErisProfileHooks implements ProfileHooks, ProfileMixinSupport.Handler {

    private static final int MAX_PROPERTIES = 16;

    private final System.Logger logger;
    private final SimpleHookPoint<ProfileLookup> lookup;
    private final SimpleHookPoint<ProfileFill> fill;
    private final ActivatingHookPoint<ProfileLookup> lookupActive;
    private final ActivatingHookPoint<ProfileFill> fillActive;
    private volatile boolean failed;
    // Guarded by this.
    private boolean closed;

    ErisProfileHooks(System.Logger logger) {
        this.logger = logger;
        this.lookup = new SimpleHookPoint<>("profile.lookup", logger);
        this.fill = new SimpleHookPoint<>("profile.fill", logger);
        this.lookupActive = new ActivatingHookPoint<>(lookup, this::sync);
        this.fillActive = new ActivatingHookPoint<>(fill, this::sync);
    }

    @Override
    public HookPoint<ProfileLookup> lookup() {
        return lookupActive;
    }

    @Override
    public HookPoint<ProfileFill> fill() {
        return fillActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        // A player head needs the handler for either hook: textures a lookup answered with must
        // send no session request.
        boolean any = lookup.hasSubscribers() || fill.hasSubscribers();
        ProfileMixinSupport.set(any ? this : null);
    }

    synchronized void close() {
        closed = true;
        ProfileMixinSupport.clear(this);
    }

    @Override
    public void lookup(
            String name, ProfileLookupCallback callback, Consumer<ProfileLookupCallback> request) {
        if (!lookup.hasSubscribers()) {
            request.accept(callback);
            return;
        }
        GameProfile answer = null;
        try {
            ProfileLookup before = new ProfileLookup(Phase.BEFORE, name, Optional.empty());
            lookup.fire(before);
            answer = before.answer().map(data -> profile(data.uuid(), name, data)).orElse(null);
        } catch (Throwable t) {
            failed("lookup", t);
        }
        if (answer != null) {
            // As Paper: no request, and so no lookup event.
            callback.onProfileLookupSucceeded(answer);
            return;
        }
        request.accept(
                new ProfileLookupCallback() {
                    @Override
                    public void onProfileLookupSucceeded(GameProfile profile) {
                        try {
                            lookup.fire(
                                    new ProfileLookup(
                                            Phase.AFTER, name, Optional.of(data(profile))));
                        } catch (Throwable t) {
                            failed("lookup", t);
                        }
                        callback.onProfileLookupSucceeded(profile);
                    }

                    @Override
                    public void onProfileLookupFailed(String asked, Exception e) {
                        callback.onProfileLookupFailed(asked, e);
                    }
                });
    }

    @Override
    public ProfileResult fill(GameProfile known, UUID id, Function<UUID, ProfileResult> request) {
        GameProfile profile = known;
        UUID asked = id;
        try {
            ProfileData given = known != null ? data(known) : new ProfileData(id, "", List.of());
            ProfileData wanted = given;
            if (fill.hasSubscribers()) {
                ProfileFill before = new ProfileFill(Phase.BEFORE, given);
                fill.fire(before);
                wanted = before.profile();
            }
            if (!wanted.equals(given)) {
                // A name the game cannot encode would sit in the head and throw when the chunk is
                // sent or the item saved: the given one stays.
                String name =
                        StringUtil.isValidPlayerName(wanted.name()) ? wanted.name() : given.name();
                profile = profile(wanted.uuid(), name, wanted);
                asked = wanted.uuid();
            }
        } catch (Throwable t) {
            failed("fill", t);
            profile = known;
            asked = id;
        }
        // As Paper: a profile that already has textures is complete.
        if (profile != null && profile.getProperties().containsKey("textures")) {
            return new ProfileResult(profile, Set.of());
        }
        ProfileResult result = request.apply(asked);
        if (result == null || !fill.hasSubscribers()) {
            return result;
        }
        try {
            ProfileData found = data(result.profile());
            ProfileFill after = new ProfileFill(Phase.AFTER, found);
            fill.fire(after);
            if (!after.profile().properties().equals(found.properties())) {
                // Paper keeps only the property changes: the name and the id stay.
                return new ProfileResult(
                        profile(
                                result.profile().getId(),
                                result.profile().getName(),
                                after.profile()),
                        result.actions());
            }
        } catch (Throwable t) {
            failed("fill", t);
        }
        return result;
    }

    private static ProfileData data(GameProfile profile) {
        List<ProfileProperty> properties = new ArrayList<>();
        for (Property property : profile.getProperties().values()) {
            properties.add(
                    new ProfileProperty(
                            property.name(),
                            property.value(),
                            Optional.ofNullable(property.signature())));
        }
        return new ProfileData(profile.getId(), profile.getName(), properties);
    }

    private static GameProfile profile(UUID uuid, String name, ProfileData properties) {
        GameProfile profile = new GameProfile(uuid, name);
        for (ProfileProperty property : properties.properties()) {
            // The most the game's codecs encode.
            if (profile.getProperties().size() == MAX_PROPERTIES) {
                break;
            }
            profile.getProperties()
                    .put(
                            property.name(),
                            new Property(
                                    property.name(),
                                    property.value(),
                                    property.signature().orElse(null)));
        }
        return profile;
    }

    private void failed(String what, Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris profile "
                            + what
                            + " hook failed and was skipped (the game goes on): "
                            + t);
        }
    }
}
