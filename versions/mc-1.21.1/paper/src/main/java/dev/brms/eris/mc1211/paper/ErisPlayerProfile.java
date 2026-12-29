// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPlayerProfile;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * A mutable game profile: name, UUID and properties. Completion uses the profile cache (main thread
 * only) and the session service through {@code ProfileBridge#lookup}; the textures object is a copy
 * of the {@code textures} property.
 */
@SuppressWarnings({"unchecked", "rawtypes"}) // inherited stubs use erased signatures
@org.bukkit.configuration.serialization.SerializableAs("PlayerProfile")
public final class ErisPlayerProfile extends UnsupportedPlayerProfile {

    private final ErisServer server;
    private volatile UUID uuid;
    private volatile String name;
    private final Map<String, ProfileProperty> properties = new LinkedHashMap<>();

    // The properties of the player are not known to this profile: it was made without them and no
    // plugin has removed any since.
    private volatile boolean unread;

    void propertiesUnread() {
        unread = properties.isEmpty();
    }

    /**
     * Whether this profile is empty only because nothing could be read, so that writing it back to
     * its own player must not erase what the player has.
     */
    synchronized boolean lacksUnreadProperties() {
        return unread && properties.isEmpty();
    }

    // Set by an OfflinePlayer found by an unproven name; see unprovenName().
    private volatile String askedName;
    private volatile UUID askedUuid;

    void unproven(String name) {
        this.askedUuid = uuid;
        this.askedName = name;
    }

    /**
     * The name a ban or pardon of this profile must go by, or null. Null too once a plugin has set
     * another UUID.
     */
    String unprovenName() {
        return askedName != null && java.util.Objects.equals(askedUuid, uuid) ? askedName : null;
    }

    ErisPlayerProfile(ErisServer server, UUID uuid, String name) {
        this.server = server;
        this.uuid = uuid;
        this.name = name;
    }

    ErisPlayerProfile(ErisServer server, ProfileData data) {
        this(server, data.uuid(), data.name().isEmpty() ? null : data.name());
        data.properties()
                .forEach(p ->
                        properties.put(
                                p.name(),
                                new ProfileProperty(
                                        p.name(), p.value(), p.signature().orElse(null))));
    }

    @Override
    public String getName() {
        return name;
    }

    /** The most properties of a profile the game can send ({@code GAME_PROFILE_PROPERTIES}). */
    static final int MAX_PROPERTIES = 16;

    static final String TOO_MANY_PROPERTIES = "Cannot add more than 16 properties to a profile";

    /** The game's player name rule ({@code StringUtil#isValidPlayerName}), "" included. */
    static boolean isValidName(String name) {
        return name.length() <= 16 && name.chars().allMatch(c -> c > 32 && c < 127);
    }

    /**
     * As Paper's {@code CraftPlayerProfile#createAuthLibProfile} (build 133, {@code javap -c}): the
     * game cannot encode other names. Only what a plugin gives is checked, not game data.
     */
    static String checkName(String name) {
        Preconditions.checkArgument(
                name == null || name.length() <= 16, "Name cannot be longer than 16 characters");
        Preconditions.checkArgument(
                name == null || isValidName(name),
                "The name of the profile contains invalid characters: %s",
                name);
        return name;
    }

    @Override
    public String setName(String name) {
        checkName(name);
        String previous = this.name;
        this.name = name;
        return previous;
    }

    @Override
    public UUID getId() {
        return uuid;
    }

    @Override
    public UUID getUniqueId() {
        return uuid;
    }

    @Override
    public UUID setId(UUID uuid) {
        UUID previous = this.uuid;
        this.uuid = uuid;
        return previous;
    }

    /**
     * A live, mutable view of the properties, as Paper's {@code CraftPlayerProfile#getProperties}
     * returns its {@code PropertySet} (build 133, {@code javap -c}: it returns the field):
     * SkinsRestorer calls {@code removeIf} and {@code add} on it and then {@code setPlayerProfile}.
     * Properties are keyed by name, so adding one replaces the property of the same name.
     */
    @Override
    public Set<ProfileProperty> getProperties() {
        return propertyView;
    }

    private final Set<ProfileProperty> propertyView = new PropertyView();

    private final class PropertyView extends java.util.AbstractSet<ProfileProperty> {
        @Override
        public int size() {
            synchronized (ErisPlayerProfile.this) {
                return properties.size();
            }
        }

        @Override
        public boolean contains(Object o) {
            synchronized (ErisPlayerProfile.this) {
                return o instanceof ProfileProperty p && p.equals(properties.get(p.getName()));
            }
        }

        @Override
        public boolean add(ProfileProperty property) {
            synchronized (ErisPlayerProfile.this) {
                boolean changed = !property.equals(properties.get(property.getName()));
                setProperty(property);
                return changed;
            }
        }

        @Override
        public boolean remove(Object o) {
            synchronized (ErisPlayerProfile.this) {
                return o instanceof ProfileProperty p && properties.remove(p.getName(), p);
            }
        }

        @Override
        public void clear() {
            ErisPlayerProfile.this.clearProperties();
        }

        @Override
        public java.util.Iterator<ProfileProperty> iterator() {
            java.util.List<ProfileProperty> snapshot;
            synchronized (ErisPlayerProfile.this) {
                snapshot = new ArrayList<>(properties.values());
            }
            java.util.Iterator<ProfileProperty> inner = snapshot.iterator();
            return new java.util.Iterator<>() {
                private ProfileProperty last;

                @Override
                public boolean hasNext() {
                    return inner.hasNext();
                }

                @Override
                public ProfileProperty next() {
                    last = inner.next();
                    return last;
                }

                @Override
                public void remove() {
                    if (last == null) {
                        throw new IllegalStateException();
                    }
                    ErisPlayerProfile.this.removeProperty(last.getName());
                    last = null;
                }
            };
        }
    }

    @Override
    public synchronized boolean hasProperty(String property) {
        return properties.containsKey(property);
    }

    /** As Paper (build 133): a seventeenth name is refused, replacing one is not. */
    @Override
    public synchronized void setProperty(ProfileProperty property) {
        Preconditions.checkArgument(
                properties.containsKey(property.getName()) || properties.size() < MAX_PROPERTIES,
                TOO_MANY_PROPERTIES);
        load(property);
    }

    /**
     * A property of data that already exists (a head, a saved profile): kept without the limit, so
     * that reading never fails. Writing it back is checked.
     */
    synchronized void load(ProfileProperty property) {
        properties.put(property.getName(), property);
    }

    @Override
    public synchronized void setProperties(Collection newProperties) {
        for (Object property : newProperties) {
            setProperty((ProfileProperty) property);
        }
    }

    @Override
    public synchronized boolean removeProperty(String property) {
        unread = false;
        return properties.remove(property) != null;
    }

    @Override
    public synchronized void clearProperties() {
        unread = false;
        properties.clear();
    }

    @Override
    public org.bukkit.profile.PlayerTextures getTextures() {
        return new ErisPlayerTextures(getProperties());
    }

    @Override
    public void setTextures(org.bukkit.profile.PlayerTextures textures) {
        ErisPlayerTextures mine;
        if (textures == null) {
            mine = new ErisPlayerTextures();
        } else if (textures instanceof ErisPlayerTextures other) {
            mine = other;
        } else {
            mine = new ErisPlayerTextures();
            mine.setSkin(textures.getSkin(), textures.getSkinModel());
            mine.setCape(textures.getCape());
        }
        ProfileProperty property = mine.toProperty();
        if (property == null) {
            removeProperty("textures");
        } else {
            setProperty(property);
        }
    }

    @Override
    public boolean isComplete() {
        return uuid != null && name != null && !name.isEmpty();
    }

    @Override
    public boolean completeFromCache() {
        return completeFromCache(false);
    }

    @Override
    public boolean completeFromCache(boolean onlineMode) {
        return completeFromCache(onlineMode, false);
    }

    @Override
    public boolean completeFromCache(boolean lookupUUID, boolean onlineMode) {
        if (!server.isPrimaryThread()) {
            return isComplete();
        }
        if (uuid != null) {
            server.bridge().profiles().cached(uuid).ifPresent(this::absorb);
        } else if (name != null) {
            completeByName(name);
        }
        return isComplete();
    }

    /**
     * The current holder of the name first. The cache's match alone may be a former holder, so a
     * profile completed from it is marked: a ban of it goes by the name (ADR-054).
     */
    private void completeByName(String asked) {
        var profiles = server.bridge().profiles();
        Optional<ProfileData> owner = profiles.currentOwner(asked);
        if (owner.isPresent()) {
            absorb(owner.get());
            profiles.cached(owner.get().uuid()).ifPresent(this::absorb);
            return;
        }
        profiles.cached(asked)
                .ifPresent(match -> {
                    absorb(match);
                    unproven(asked);
                });
    }

    @Override
    public boolean complete(boolean textures) {
        return complete(textures, false);
    }

    @Override
    public boolean complete(boolean textures, boolean onlineMode) {
        completeFromCache(onlineMode, onlineMode);
        if (textures && !hasProperty("textures") && uuid != null) {
            server.bridge().profiles().lookup(uuid).join().ifPresent(this::absorb);
        }
        return isComplete() && (!textures || hasProperty("textures"));
    }

    @Override
    public CompletableFuture<PlayerProfile> update() {
        if (uuid == null) {
            return CompletableFuture.completedFuture(this);
        }
        return server.bridge()
                .profiles()
                .lookup(uuid)
                .thenApply(data -> {
                    data.ifPresent(this::absorb);
                    return this;
                });
    }

    private synchronized void absorb(ProfileData data) {
        if (uuid == null) {
            uuid = data.uuid();
        }
        if (name == null && !data.name().isEmpty()) {
            name = data.name();
        }
        data.properties()
                .forEach(p ->
                        properties.put(
                                p.name(),
                                new ProfileProperty(
                                        p.name(), p.value(), p.signature().orElse(null))));
    }

    @Override
    public synchronized ErisPlayerProfile clone() {
        ErisPlayerProfile copy = new ErisPlayerProfile(server, uuid, name);
        copy.properties.putAll(properties);
        copy.unread = unread;
        copy.askedName = askedName;
        copy.askedUuid = askedUuid;
        return copy;
    }

    @Override
    public synchronized Map<String, Object> serialize() {
        Map<String, Object> result = new LinkedHashMap<>();
        if (uuid != null) {
            result.put("uniqueId", uuid.toString());
        }
        if (name != null) {
            result.put("name", name);
        }
        if (!properties.isEmpty()) {
            List<Object> list = new ArrayList<>();
            for (ProfileProperty p : properties.values()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("name", p.getName());
                entry.put("value", SavedTypes.savable(p.getValue()));
                if (p.getSignature() != null) {
                    entry.put("signature", p.getSignature());
                }
                list.add(entry);
            }
            result.put("properties", list);
        }
        return result;
    }

    /** Called by Bukkit's configuration serialization with the map {@link #serialize} wrote. */
    public static ErisPlayerProfile deserialize(Map<String, Object> map) {
        ErisServer server = (ErisServer) org.bukkit.Bukkit.getServer();
        Object id = map.get("uniqueId");
        ErisPlayerProfile profile =
                server.objects()
                        .profile(
                                id == null ? null : UUID.fromString((String) id),
                                map.get("name") == null
                                        ? null
                                        : checkName(SavedTypes.text(map.get("name"))));
        if (map.get("properties") instanceof List<?> list) {
            for (Object raw : list) {
                Map<?, ?> entry = (Map<?, ?>) raw;
                profile.load(
                        new ProfileProperty(
                                SavedTypes.text(entry.get("name")),
                                SavedTypes.text(entry.get("value")),
                                entry.get("signature") == null
                                        ? null
                                        : SavedTypes.text(entry.get("signature"))));
            }
        }
        return profile;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisPlayerProfile profile
                && java.util.Objects.equals(uuid, profile.uuid)
                && java.util.Objects.equals(name, profile.name)
                && getProperties().equals(profile.getProperties());
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(uuid, name);
    }

    @Override
    public String toString() {
        return "ErisPlayerProfile{id="
                + uuid
                + ", name="
                + name
                + ", properties="
                + properties.values().stream()
                        .map(ProfileProperty::getName)
                        .collect(Collectors.toList())
                + "}";
    }
}
