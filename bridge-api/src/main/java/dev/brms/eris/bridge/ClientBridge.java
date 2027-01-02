// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Packets that change only what one client sees (ADR-072). Nothing here changes the world, the
 * player or what other clients see, and the next update of the game overwrites it. Entities are
 * named by their network id, because a plugin may mean one that exists on the client alone.
 *
 * <p>A call for a player who has left does nothing. Paper does not guard these calls; the binding
 * queues them from another thread, which keeps their order among the other calls to the player.
 */
public interface ClientBridge {

    /** What to do with the client's list of chat completions. */
    enum Completions {
        ADD,
        REMOVE,
        SET
    }

    /**
     * Shows the cracks of a block.
     *
     * @param sourceId tells one digger from another
     * @param stage 0 to 9; anything else takes the cracks away
     */
    @MainThread
    void blockDamage(int sourceId, int x, int y, int z, int stage);

    /**
     * Shows a text on the front of the sign at the position, which the client must already see as a
     * sign.
     *
     * @param linesJson four JSON components
     * @param color the serialized name of a dye, such as {@code light_blue}
     */
    @MainThread
    void signText(int x, int y, int z, List<String> linesJson, String color, boolean glowing);

    /** Shows an entity with this equipment; slots that are not in the map keep what they show. */
    @MainThread
    void equipment(int entityId, Map<EquipmentSlotKind, ItemSnapshot> equipment);

    /** Shows an effect of an entity; of the player itself, its icon and look. */
    @MainThread
    void effect(int entityId, EffectInfo effect);

    @MainThread
    void removeEffect(int entityId, String effectKey);

    /** Shows another experience bar; the player's total stays what it is. */
    @MainThread
    void experience(float progress, int level);

    /**
     * Plays the animation of a hurt entity.
     *
     * @param yaw where the blow came from, as the game counts it
     */
    @MainThread
    void hurtAnimation(int entityId, float yaw);

    /** Sends an entity event, the number the game gives it (Bukkit {@code EntityEffect}). */
    @MainThread
    void entityEvent(int entityId, int event);

    /** Shows the credits. Unlike the End's own, the player is not respawned by it. */
    @MainThread
    void showCredits();

    /** Shows the demo screen. */
    @MainThread
    void showDemo();

    /** Shows the elder guardian's face. */
    @MainThread
    void showElderGuardian(boolean silent);

    /** Changes the words the client completes in chat. */
    @MainThread
    void completions(Completions change, List<String> words);

    /** Offers a pack beside the ones the client has; the answers come as its status. */
    @MainThread
    void addResourcePack(ResourcePack pack);

    /** Takes a pack away; every pack, the server's own included, when {@code id} is empty. */
    @MainThread
    void removeResourcePack(Optional<UUID> id);

    /** Makes the client believe an operator level, 0 to 4; the server still checks. */
    @MainThread
    void permissionLevel(int level);

    /** Shows another border; empty shows the world's again. A change of world also does that. */
    @MainThread
    void border(Optional<BorderView> border);

    /** Sends the client to another server, which must accept transfers. */
    @MainThread
    void transfer(String host, int port);
}
