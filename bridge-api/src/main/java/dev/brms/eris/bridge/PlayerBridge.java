// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;
import java.util.UUID;

/**
 * A connected player. Identity is the UUID, never a game object. A player is a living entity: the
 * entity members (location, teleport, health) come from {@link LivingEntityBridge}. The one
 * exception is a mod machine, which has {@link #machine()} (ADR-040).
 */
public interface PlayerBridge extends CommandSenderBridge, LivingEntityBridge {

    /** The player's stable identity. */
    @Override
    @AnyThread
    UUID uuid();

    /**
     * The current game object behind this player, opaque on purpose: {@code bridge-api} must not
     * name Minecraft types. It is the live {@code ServerPlayer} and changes on respawn and
     * dimension change, so never cache it. {@code null} when the player has left.
     *
     * <p>Only {@code versions/*}{@code /platform} (the implementer) and the CraftBukkit layer
     * {@code versions/*}{@code /craftbukkit} may call it; an architecture rule enforces this
     * (ADR-012, roadmap G3).
     */
    @Override
    @MainThread
    Object nativeHandle();

    /** The player's game mode (racy snapshot). */
    @AnyThread
    GameModeKind gameMode();

    /** Changes the game mode through the game's own path, so mods see the change. */
    @MainThread
    void setGameMode(GameModeKind mode);

    /** Food level, 0 to 20 (racy snapshot). */
    @AnyThread
    int foodLevel();

    /** Sets the food level, clamped to 0 to 20. */
    @MainThread
    void setFoodLevel(int level);

    /** Saturation (racy snapshot). */
    @AnyThread
    float saturation();

    /** Sets the saturation, clamped to the food level. */
    @MainThread
    void setSaturation(float saturation);

    /** Whether the player may fly (racy snapshot). */
    @AnyThread
    boolean allowFlight();

    /** Sets whether the player may fly; a player who may not fly stops flying. */
    @MainThread
    void setAllowFlight(boolean allow);

    /** Whether the player is flying (racy snapshot). */
    @AnyThread
    boolean isFlying();

    /** Starts or stops flying; ignored unless {@link #allowFlight()}. */
    @MainThread
    void setFlying(boolean flying);

    /** Disconnects the player with a legacy-formatted reason. */
    @MainThread
    void kick(String legacyReason);

    /** The player's bed or respawn anchor position, if one is set and the world is loaded. */
    @MainThread
    Optional<LocationRecord> respawnPoint();

    /**
     * The player's own inventory: 41 slots in Bukkit's layout (hotbar 0-8, main 9-35, boots,
     * leggings, chestplate, helmet 36-39, off hand 40), the same object on every call.
     */
    @MainThread
    InventoryBridge inventory();

    /** The player's ender chest, 27 slots. */
    @MainThread
    InventoryBridge enderChest();

    /** The selected hotbar slot, 0 to 8. */
    @MainThread
    int heldSlot();

    /** Selects a hotbar slot, 0 to 8, and tells the client. Fires no {@link HeldSlotChange}. */
    @MainThread
    void setHeldSlot(int slot);

    /** The stack on the player's cursor while a container is open; empty otherwise. */
    @MainThread
    ItemSnapshot cursorItem();

    /** Sets the cursor stack and resends it to the client. */
    @MainThread
    void setCursorItem(ItemSnapshot stack);

    /** What the player has open. */
    @MainThread
    OpenView openView();

    /**
     * Opens a container for the player, closing the one that is open first. Fires the close hook
     * for the old one and the open hook for the new one.
     *
     * @return {@code false} when the player is dead, removed, or the open was refused
     */
    @MainThread
    boolean open(InventoryBridge container, String legacyTitle);

    /** Closes the open container, if any, as the game does when the player presses escape. */
    @MainThread
    void closeInventory();

    /**
     * Closes as {@link #closeInventory()}, and {@link InventoryHooks#close()} gets {@code reason}.
     * Without a reason it is {@link InventoryClose.Reason#PLUGIN}.
     */
    @MainThread
    default void closeInventory(InventoryClose.Reason reason) {
        closeInventory();
    }

    /** Resends the whole open container and the player inventory to the client. */
    @MainThread
    void updateInventory();

    // --- Presentation (ADR-022) -------------------------------------------------------------

    /** Shows a title; texts are legacy-formatted, times in ticks. */
    @MainThread
    void sendTitle(String legacyTitle, String legacySubtitle, int fadeIn, int stay, int fadeOut);

    /**
     * Shows this player one block as {@code state} (the string form of {@link BlockTypeInfo})
     * without changing the world: a client-side fake block, as Bukkit's {@code
     * Player#sendBlockChange}. Ignored when the player is not in {@code worldKey}. From another
     * thread the packet is queued to the server thread (ADR-009), as Paper's unguarded call is
     * racy.
     */
    @AnyThread
    void sendBlockChange(String worldKey, int x, int y, int z, String state);

    /** Hides the current title ({@code reset} false) or hides it and resets its timings. */
    @MainThread
    void clearTitle(boolean reset);

    /** Stops sounds; a {@code null} key or category matches every sound or category. */
    @MainThread
    void stopSound(String soundKey, String category);

    /** The tab list name set by {@link #setTabListName}, or empty for the default. */
    @AnyThread
    java.util.Optional<String> tabListName();

    /** Sets the tab list name (legacy text) or restores the default with {@code null}. */
    @MainThread
    void setTabListName(String legacyName);

    // --- Movement and body state ------------------------------------------------------------

    /** The walking speed on Bukkit's scale, default 0.2 (racy snapshot). */
    @AnyThread
    float walkSpeed();

    /** Sets the walking speed on Bukkit's scale. */
    @MainThread
    void setWalkSpeed(float speed);

    /** The flying speed on Bukkit's scale, default 0.1 (racy snapshot). */
    @AnyThread
    float flySpeed();

    /** Sets the flying speed on Bukkit's scale. */
    @MainThread
    void setFlySpeed(float speed);

    /** Experience progress toward the next level, 0 to 1 (racy snapshot). */
    @AnyThread
    float exp();

    /** Sets the experience progress and tells the client. */
    @MainThread
    void setExp(float progress);

    /** The experience level (racy snapshot). */
    @AnyThread
    int level();

    /** Sets the level and tells the client. */
    @MainThread
    void setLevel(int level);

    /** The total experience points (racy snapshot). */
    @AnyThread
    int totalExperience();

    /** Sets the total experience points and tells the client. */
    @MainThread
    void setTotalExperience(int points);

    /** Sets the exhaustion level. */
    @MainThread
    void setExhaustion(float exhaustion);

    // --- Visibility, connection, chat ---------------------------------------------------------

    /** Whether this player can see another (racy snapshot); true unless hidden. */
    @AnyThread
    boolean canSee(PlayerBridge other);

    /**
     * Hides {@code other} from this player or shows it again: the entity and its tab list entry
     * disappear on this client, other clients are unaffected.
     */
    @MainThread
    void setCanSee(PlayerBridge other, boolean canSee);

    /** The client's remote socket address, empty for a player with no network connection. */
    @AnyThread
    java.util.Optional<java.net.InetSocketAddress> address();

    /** The client's language code in lower case with an underscore, for example {@code en_us}. */
    @AnyThread
    String locale();

    /**
     * Says a message as this player does (Bukkit's {@code Player#chat}): text starting with a slash
     * runs as a command, anything else goes through the chat path including the chat hook.
     */
    @MainThread
    void chat(String message);

    /** Re-sends the command tree to the client. */
    @MainThread
    void updateCommands();

    /**
     * A statistic by the game's statistic-type key (for example {@code minecraft:custom} or {@code
     * minecraft:mined}) and value key (for example {@code minecraft:play_time} or {@code
     * minecraft:stone}); 0 when unknown.
     */
    @AnyThread
    int statistic(String statTypeKey, String valueKey);

    /** Sets a statistic; ignored when the type or value is unknown. */
    @MainThread
    void setStatistic(String statTypeKey, String valueKey, int value);

    // --- Per-player time, weather and navigation ------------------------------------------------

    /** Shows this player a time of day: fixed, or ticking on from {@code dayTime}. */
    @MainThread
    void setClientTime(long dayTime, boolean fixed);

    /** Goes back to the world's own time. */
    @MainThread
    void resetClientTime();

    /** Shows this player rain or clear sky regardless of the world. */
    @MainThread
    void setClientWeather(boolean raining);

    /** Goes back to the world's own weather. */
    @MainThread
    void resetClientWeather();

    /** Points the compass at a place. */
    @MainThread
    void setCompassTarget(LocationRecord target);

    /** The compass target (racy snapshot). */
    @AnyThread
    LocationRecord compassTarget();

    /** Sets the respawn point; {@code force} keeps it even when no bed is there. */
    @MainThread
    void setRespawnPoint(LocationRecord at, boolean force);

    /**
     * Opens a block-less workstation menu ({@code minecraft:crafting}, {@code minecraft:anvil},
     * {@code minecraft:grindstone}, {@code minecraft:loom}, {@code minecraft:cartography_table},
     * {@code minecraft:smithing}, {@code minecraft:stonecutter}) with a legacy title.
     *
     * @return {@code false} for an unknown key or when the player is dead
     */
    @MainThread
    boolean openWorkstation(String menuTypeKey, String legacyTitle);

    /**
     * Sends one level-event packet ({@code ClientboundLevelEventPacket}, global flag false) to this
     * player only, for {@code Player#playEffect}. No distance or world check, as Paper (ADR-022
     * Amendment C).
     */
    @MainThread
    void playLevelEvent(LocationRecord at, int eventId, int data);

    /**
     * Replaces the properties of this player's game profile (name and UUID never change), then
     * refreshes the player for itself and for every viewer that can see it, as Paper's {@code
     * CraftPlayer#setPlayerProfile} does (ADR-035). The profile object is replaced, not mutated.
     * Before the join has listed the player, only the profile is replaced. Does not fire respawn,
     * clone or dimension events.
     *
     * <p>Off the main thread the platform throws {@code IllegalStateException}; the binding queues
     * the call with one warning (ADR-009, class 3).
     */
    @MainThread
    void setProfileProperties(java.util.List<ProfileProperty> properties);

    /**
     * Same as {@link #setProfileProperties(java.util.List)}, naming the caller for the one INFO
     * line of the first refresh (ADR-035 Amendment A). The binding captures the plugin name when
     * the plugin calls and passes it on, also through a queued call, so a call queued by the async
     * guard still names the right plugin. {@code origin} may be null (unknown caller).
     */
    @MainThread
    default void setProfileProperties(java.util.List<ProfileProperty> properties, String origin) {
        // ADR-035 Amendment A: the platform overrides this and lets the one-argument form delegate.
        setProfileProperties(properties);
    }

    /**
     * Sends one {@code ClientboundSetHealthPacket} with exactly these values to this player only
     * (Paper's {@code Player#sendHealthUpdate(double, int, float)}, ADR-035 Amendment C). It reads
     * and changes no server state: the player's real health, food level and saturation stay as they
     * are, and no event fires. {@code health} is passed through as the packet's value (the binding
     * resolves health scaling for the zero-argument form), narrowed to a float; the values are not
     * clamped, as on Paper.
     *
     * <p>Off the main thread the platform throws {@code IllegalStateException}; the binding queues
     * the call with one warning (ADR-009, class 3). The default throws {@code
     * UnsupportedOperationException} so existing implementers keep compiling until the platform
     * track overrides it.
     */
    @MainThread
    default void sendHealthUpdate(double health, int foodLevel, float saturation) {
        throw new UnsupportedOperationException("sendHealthUpdate");
    }

    /**
     * Shows {@code book} in this player's book screen, for Bukkit's {@code Player#openBook} and
     * Adventure's {@code Audience#openBook} (ADR-022 Amendment H). Packets only: the client is told
     * that its selected slot holds the book, then to open it, then what the slot really holds. The
     * server's inventory is never written, so the player cannot lose or gain an item, and no event
     * fires. Text components of the book are sent as they are, not resolved. Does nothing when the
     * player has left.
     *
     * <p>Throws {@code IllegalArgumentException}, with nothing sent, when {@code book} is not a
     * {@code minecraft:written_book} or its components do not parse. Off the main thread the
     * platform throws {@code IllegalStateException}; the binding queues the call with one warning
     * (ADR-009, class 3).
     */
    @MainThread
    void openBook(ItemSnapshot book);

    /**
     * Sends one plugin message to this player on {@code channel} (wire id, ADR-037). Returns false
     * when nothing was sent: no payload bridge, the channel is registered by a mod or built in, the
     * client did not register the channel, or the data exceeds 1 MiB. Callable from any thread; the
     * platform hops to the network thread itself and never blocks. The default returns false, so
     * existing implementers keep compiling.
     */
    @AnyThread
    default boolean sendPluginMessage(String channel, byte[] data) {
        return false;
    }

    /**
     * The channels this player's client registered with {@code minecraft:register} (ADR-037), a
     * racy immutable snapshot. The default is empty.
     */
    @AnyThread
    default java.util.Set<String> pluginChannels() {
        return java.util.Set.of();
    }

    // --- ADR-055 ----------------------------------------------------------------------------

    /**
     * Gives experience points, or takes them when negative, through the game's own {@code
     * giveExperiencePoints}: progress, level, total and score follow, and NeoForge's experience
     * events fire, so a mod may change or refuse it. Mending is not applied.
     */
    @MainThread
    void giveExperience(int points);

    /**
     * Repairs one random damaged item in use that has a repair-with-experience effect, at the rate
     * of the game and of the item's mod. The points are not given to the player.
     *
     * @param points the points on offer
     * @return the points left over; all of them when nothing was repaired or the player has left
     */
    @MainThread
    int applyMending(int points);

    // --- ADR-056: action bar, titles, tab list and sounds --------------------------------------
    // Packets to this player only; nothing happens when the player has left. Every text is a JSON
    // component as in {@link #sendComponent}; text that does not parse is shown as plain text.

    /** Shows a text above the hotbar. */
    @MainThread
    void sendActionBar(String componentJson);

    /**
     * Sets how long titles last on this client, in ticks. It applies to the title on the screen and
     * to later ones, until {@code clearTitle(true)}. A negative value leaves that time as it is.
     */
    @MainThread
    void setTitleTimes(int fadeIn, int stay, int fadeOut);

    /** Shows a title, with the subtitle and the times the client has. */
    @MainThread
    void sendTitleComponent(String componentJson);

    /** Sets the subtitle. The client shows it with a title, so send it before the title. */
    @MainThread
    void sendSubtitleComponent(String componentJson);

    /**
     * Sets the text above and below the tab list. Both parts are always replaced; {@code null}
     * clears one. Goes through the state NeoForge keeps on the player, so mods read the same texts.
     */
    @MainThread
    void setTabListComponents(String headerJson, String footerJson);

    /**
     * Plays a sound at a place to this player only. {@code soundKey} is a registry key or a
     * free-form resource location, as the game's {@code /playsound} accepts; a key that is no
     * resource location plays nothing. {@code category} is the sound source name in upper case, for
     * example {@code MASTER}. Neither may be {@code null}.
     *
     * @param seed picks the variant of the sound; equal seeds give the same one on every client
     */
    @MainThread
    void playSound(
            LocationRecord at,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed);

    /**
     * Plays a sound that follows an entity, to this player only. The client ignores it when it does
     * not know the entity; nothing is sent when the entity is gone.
     */
    @MainThread
    void playSound(
            EntityBridge emitter,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed);

    /**
     * The identity of the mod machine behind this object, or empty for a connected player
     * (ADR-040). Fixed when the object is made. When present, {@link #uuid()} and {@link #name()}
     * are those of the identity, and the UUID may be the one of a player who is online: such an
     * object must never be looked up, cached or attached to permissions by UUID, or the machine
     * becomes its owner. The one exception is {@link MachineIdentity.Kind#ACTING}, which is the
     * player himself: the binding answers it with his own object.
     */
    @AnyThread
    default Optional<MachineIdentity> machine() {
        return Optional.empty();
    }

    // --- ADR-066: the default throws until the platform implements it --------------------------

    /**
     * Sends particles to this player only, whatever the distance: the client decides what it shows.
     * The position is read in the player's world.
     *
     * @throws IllegalArgumentException as {@link WorldBridge#spawnParticles}
     */
    @MainThread
    default void spawnParticles(ParticleBurst burst) {
        throw new UnsupportedOperationException("PlayerBridge#spawnParticles");
    }

    // --- ADR-067: the defaults throw until the platform implements them ------------------------

    /**
     * The connection's round trip time in milliseconds, as the game last measured it (racy
     * snapshot; Bukkit {@code getPing}). 0 before the first measurement and while the player has no
     * connection yet, during {@link PlayerLogin} and {@link PlayerSpawnLocation}. After the player
     * left, the last value stays.
     */
    @AnyThread
    default int latency() {
        throw new UnsupportedOperationException("PlayerBridge#latency");
    }

    /**
     * Respawns a dead player as if the player had pressed the button, with {@link
     * RespawnCause#PLUGIN}. It does nothing when the player is alive, has left or is respawning
     * already. A hardcore world does not make the player a spectator here, as on Paper.
     *
     * <p>When this returns the player lives, and a teleport right after it works. The one exception
     * is a call while the game still handles this player's death, for example from {@link
     * PlayerDeath}: the respawn then waits until that death is finished, so no drop is lost or
     * doubled, and it is dropped when the player is no longer dead or has left by then.
     */
    @MainThread
    default void respawn() {
        throw new UnsupportedOperationException("PlayerBridge#respawn");
    }

    /**
     * The player's own crafting grid (ADR-070): five slots, the result first and then the grid.
     * Default: none.
     */
    @MainThread
    default Optional<InventoryBridge> craftingGrid() {
        return Optional.empty();
    }

    /**
     * The ticks until the player may pick up the next experience orb (racy snapshot; Bukkit {@code
     * getExpCooldown}). Default: none.
     */
    @AnyThread
    default int experienceCooldown() {
        return 0;
    }

    /**
     * Sets {@link #experienceCooldown()}; less than 0 is taken as 0. The platform asks {@link
     * ExperienceHooks#cooldown()} once, with {@link ExperienceCooldown.Reason#PLUGIN}, and writes
     * its answer: the binding fires nothing itself.
     */
    @MainThread
    default void setExperienceCooldown(int ticks) {}
}
