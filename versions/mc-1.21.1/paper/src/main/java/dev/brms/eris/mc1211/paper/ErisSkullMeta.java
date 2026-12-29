// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.ItemSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.SkullMeta;

/** Meta of heads ({@code profile} and {@code note_block_sound}). */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisSkullMeta extends ErisItemMeta implements SkullMeta {

    static final String PROFILE = "minecraft:profile";
    static final String SOUND = "minecraft:note_block_sound";

    ErisSkullMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    /** The profile compound, also for the short form that is only a name; null when none. */
    static Map<String, Object> profileMap(Object tree) {
        if (tree instanceof String name) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", name);
            return map;
        }
        return tree instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }

    private Map<String, Object> profile() {
        return profileMap(tree(PROFILE));
    }

    private static UUID uuid(Object value) {
        if (value instanceof int[] a && a.length == 4) {
            return new UUID(
                    (long) a[0] << 32 | a[1] & 0xFFFFFFFFL, (long) a[2] << 32 | a[3] & 0xFFFFFFFFL);
        }
        return null;
    }

    private static int[] ints(UUID id) {
        long most = id.getMostSignificantBits();
        long least = id.getLeastSignificantBits();
        return new int[] {(int) (most >> 32), (int) most, (int) (least >> 32), (int) least};
    }

    /** The saved form of a profile, of an item and of a head block alike. */
    /**
     * The compound of a profile, for every write of an item or a block. It refuses what the game
     * cannot save or send, before anything changes: a name outside the player name rule and more
     * than 16 properties.
     */
    static Map<String, Object> profileTag(
            UUID id, String name, Iterable<ProfileProperty> properties) {
        ErisPlayerProfile.checkName(name);
        Map<String, Object> map = new LinkedHashMap<>();
        if (id != null) {
            map.put("id", ints(id));
        }
        if (name != null) {
            map.put("name", name);
        }
        List<Object> list = new ArrayList<>();
        for (ProfileProperty property : properties) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", property.getName());
            if (property.getSignature() != null) {
                entry.put("signature", property.getSignature());
            }
            entry.put("value", property.getValue());
            list.add(entry);
        }
        Preconditions.checkArgument(
                list.size() <= ErisPlayerProfile.MAX_PROPERTIES,
                ErisPlayerProfile.TOO_MANY_PROPERTIES);
        if (!list.isEmpty()) {
            map.put("properties", list);
        }
        return map;
    }

    private void putProfile(UUID id, String name, Iterable<ProfileProperty> properties) {
        put(PROFILE, profileTag(id, name, properties));
    }

    static PlayerProfile readProfile(ErisServer server, Object tree) {
        Map<String, Object> map = profileMap(tree);
        if (map == null) {
            return null;
        }
        ErisPlayerProfile result =
                new ErisPlayerProfile(
                        server,
                        uuid(map.get("id")),
                        map.get("name") instanceof String name ? name : null);
        if (map.get("properties") instanceof List<?> list) {
            for (Object raw : list) {
                Map<String, Object> entry = (Map<String, Object>) raw;
                result.load(
                        new ProfileProperty(
                                (String) entry.get("name"),
                                (String) entry.get("value"),
                                (String) entry.get("signature")));
            }
        }
        return result;
    }

    /** Paper's {@code validateSkullProfile} (build 133), which {@code setOwnerProfile} applies. */
    static void checkOwnerProfile(org.bukkit.profile.PlayerProfile profile) {
        boolean present =
                profile.getName() != null
                        || profile.getUniqueId() != null
                        // Paper asks for the property only; its value is not decoded.
                        || (profile instanceof PlayerProfile paper
                                ? paper.hasProperty("textures")
                                : profile.getTextures().getSkin() != null
                                        || profile.getTextures().getCape() != null);
        Preconditions.checkArgument(present, "The skull profile is missing a name or textures!");
    }

    static OfflinePlayer owningPlayer(ErisServer server, Object tree) {
        Map<String, Object> map = profileMap(tree);
        if (map == null) {
            return null;
        }
        UUID id = uuid(map.get("id"));
        if (id != null) {
            return server.getOfflinePlayer(id);
        }
        String name = map.get("name") instanceof String known ? known : null;
        return name == null || name.isEmpty() ? null : server.getOfflinePlayer(name);
    }

    /**
     * The name stored for an owning player: as Paper, empty when unknown. Also empty for one the
     * game cannot encode (a fake player of a mod or plugin); the id still says who it is.
     */
    static String ownerName(String name) {
        return name != null && ErisPlayerProfile.isValidName(name) ? name : "";
    }

    private PlayerProfile read() {
        return readProfile(server(), tree(PROFILE));
    }

    private void write(PlayerProfile profile) {
        putProfile(profile.getId(), profile.getName(), profile.getProperties());
    }

    @Override
    public String getOwner() {
        Map<String, Object> map = profile();
        if (map == null) {
            return null;
        }
        return map.get("name") instanceof String name ? name : null;
    }

    @Override
    public boolean hasOwner() {
        return profile() != null;
    }

    @Override
    public boolean setOwner(String owner) {
        // Paper checks only the length here and keeps a head it then cannot save.
        if (owner != null && !ErisPlayerProfile.isValidName(owner)) {
            return false;
        }
        if (owner == null) {
            clear(PROFILE);
            return true;
        }
        Player online = server().getPlayerExact(owner);
        if (online != null) {
            write(online.getPlayerProfile());
        } else {
            putProfile(null, owner, List.of());
        }
        return true;
    }

    @Override
    public OfflinePlayer getOwningPlayer() {
        return owningPlayer(server(), tree(PROFILE));
    }

    @Override
    public boolean setOwningPlayer(OfflinePlayer owner) {
        if (owner == null) {
            clear(PROFILE);
        } else if (owner instanceof Player player) {
            PlayerProfile profile = player.getPlayerProfile();
            putProfile(profile.getId(), ownerName(profile.getName()), profile.getProperties());
        } else {
            putProfile(owner.getUniqueId(), ownerName(owner.getName()), List.of());
        }
        return true;
    }

    @Override
    public PlayerProfile getPlayerProfile() {
        return read();
    }

    @Override
    public void setPlayerProfile(PlayerProfile profile) {
        if (profile == null) {
            clear(PROFILE);
        } else {
            write(profile);
        }
    }

    @Override
    public org.bukkit.profile.PlayerProfile getOwnerProfile() {
        return read();
    }

    @Override
    public void setOwnerProfile(org.bukkit.profile.PlayerProfile profile) {
        if (profile == null) {
            clear(PROFILE);
            return;
        }
        checkOwnerProfile(profile);
        if (profile instanceof PlayerProfile paper) {
            write(paper);
        } else {
            putProfile(profile.getUniqueId(), profile.getName(), List.of());
        }
    }

    @Override
    public void setNoteBlockSound(NamespacedKey key) {
        if (key == null) {
            clear(SOUND);
        } else {
            put(SOUND, key.asString());
        }
    }

    @Override
    public NamespacedKey getNoteBlockSound() {
        return tree(SOUND) instanceof String key ? NamespacedKey.fromString(key) : null;
    }

    @Override
    public ErisSkullMeta clone() {
        return (ErisSkullMeta) super.clone();
    }
}
