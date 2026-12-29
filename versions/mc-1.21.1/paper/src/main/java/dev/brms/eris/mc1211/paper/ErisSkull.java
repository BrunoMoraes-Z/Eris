// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSkull;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.SkullType;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Rotatable;
import org.bukkit.entity.Player;

/**
 * A head or skull state over the tags of the block entity ({@link EntityData}), as Paper 1.21.1's
 * {@code CraftSkull}. The owner is written to player heads only, where a state without one takes it
 * off the block; a cleared note block sound stays on the block, as on Paper. {@code setOwner} does
 * not ask Mojang: a name that is not online gets the id the server knows it by.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisSkull extends UnsupportedSkull {

    private static final String PROFILE = "profile";
    private static final String SOUND = "note_block_sound";

    ErisSkull(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    private Object profile() {
        return stateData().entity().view().get(PROFILE);
    }

    private void putProfile(Object profile) {
        stateData()
                .entity()
                .edit(tags -> {
                    if (profile == null) {
                        tags.remove(PROFILE);
                    } else {
                        tags.put(PROFILE, profile);
                    }
                });
    }

    private void write(
            UUID id,
            String name,
            Iterable<com.destroystokyo.paper.profile.ProfileProperty> properties) {
        putProfile(ErisSkullMeta.profileTag(id, name, properties));
    }

    private void write(PlayerProfile profile) {
        write(profile.getId(), profile.getName(), profile.getProperties());
    }

    @Override
    public boolean hasOwner() {
        return profile() != null;
    }

    @Override
    public String getOwner() {
        Map<String, Object> map = ErisSkullMeta.profileMap(profile());
        return map != null && map.get("name") instanceof String name ? name : null;
    }

    @Override
    public boolean setOwner(String name) {
        if (name == null || !ErisPlayerProfile.isValidName(name)) {
            return false;
        }
        Player online = stateServer().getPlayerExact(name);
        if (online != null) {
            write(online.getPlayerProfile());
            return true;
        }
        OfflinePlayer known = stateServer().getOfflinePlayer(name);
        write(known.getUniqueId(), name, List.of());
        return true;
    }

    @Override
    public OfflinePlayer getOwningPlayer() {
        return ErisSkullMeta.owningPlayer(stateServer(), profile());
    }

    @Override
    public void setOwningPlayer(OfflinePlayer player) {
        if (player == null) {
            throw new NullPointerException("player");
        }
        if (player instanceof Player online) {
            PlayerProfile profile = online.getPlayerProfile();
            write(
                    profile.getId(),
                    ErisSkullMeta.ownerName(profile.getName()),
                    profile.getProperties());
        } else {
            write(player.getUniqueId(), ErisSkullMeta.ownerName(player.getName()), List.of());
        }
    }

    @Override
    public PlayerProfile getPlayerProfile() {
        return ErisSkullMeta.readProfile(stateServer(), profile());
    }

    @Override
    public void setPlayerProfile(PlayerProfile profile) {
        if (profile == null) {
            throw new NullPointerException("profile");
        }
        write(profile);
    }

    @Override
    public org.bukkit.profile.PlayerProfile getOwnerProfile() {
        return getPlayerProfile();
    }

    @Override
    public void setOwnerProfile(org.bukkit.profile.PlayerProfile profile) {
        if (profile == null) {
            putProfile(null);
            return;
        }
        ErisSkullMeta.checkOwnerProfile(profile);
        if (profile instanceof PlayerProfile paper) {
            write(paper);
        } else {
            write(profile.getUniqueId(), profile.getName(), List.of());
        }
    }

    @Override
    public NamespacedKey getNoteBlockSound() {
        return stateData().entity().view().get(SOUND) instanceof String key
                ? NamespacedKey.fromString(key)
                : null;
    }

    @Override
    public void setNoteBlockSound(NamespacedKey key) {
        stateData()
                .entity()
                .edit(tags -> {
                    if (key == null) {
                        tags.remove(SOUND);
                    } else {
                        tags.put(SOUND, key.toString());
                    }
                });
    }

    @Override
    public BlockFace getRotation() {
        return rotationOf(getBlockData());
    }

    @Override
    public void setRotation(BlockFace face) {
        setBlockData(rotated(getBlockData(), face));
    }

    /** The facing of a head's block data, standing or on a wall. */
    public static BlockFace rotationOf(BlockData data) {
        return data instanceof Rotatable rotatable
                ? rotatable.getRotation()
                : ((Directional) data).getFacing();
    }

    /** The block data of a head turned to {@code face}. */
    public static BlockData rotated(BlockData data, BlockFace face) {
        if (data instanceof Rotatable rotatable) {
            rotatable.setRotation(face);
        } else {
            ((Directional) data).setFacing(face);
        }
        return data;
    }

    @Override
    public SkullType getSkullType() {
        return typeOf(getType());
    }

    /** The legacy skull type of a head material. */
    public static SkullType typeOf(Material material) {
        return switch (material) {
            case SKELETON_SKULL, SKELETON_WALL_SKULL -> SkullType.SKELETON;
            case WITHER_SKELETON_SKULL, WITHER_SKELETON_WALL_SKULL -> SkullType.WITHER;
            case ZOMBIE_HEAD, ZOMBIE_WALL_HEAD -> SkullType.ZOMBIE;
            case PLAYER_HEAD, PLAYER_WALL_HEAD -> SkullType.PLAYER;
            case CREEPER_HEAD, CREEPER_WALL_HEAD -> SkullType.CREEPER;
            case DRAGON_HEAD, DRAGON_WALL_HEAD -> SkullType.DRAGON;
            case PIGLIN_HEAD, PIGLIN_WALL_HEAD -> SkullType.PIGLIN;
            default -> throw new IllegalArgumentException("Unknown SkullType for " + material);
        };
    }

    @Override
    public void setSkullType(SkullType skullType) {
        throw new UnsupportedOperationException("Must change block type");
    }
}
