// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandBridge;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.InventoryHooks;
import dev.brms.eris.bridge.InventoryOpen;
import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.OfflinePlayerDirectory;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerChangedWorld;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerKick;
import dev.brms.eris.bridge.PlayerLogin;
import dev.brms.eris.bridge.PlayerMove;
import dev.brms.eris.bridge.PlayerPreLogin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.ProfileBridge;
import dev.brms.eris.bridge.ServerInfoBridge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.bridge.WorldDirectory;
import dev.brms.eris.bridge.WorldHooks;
import dev.brms.eris.bridge.WorldLoad;
import dev.brms.eris.bridge.WorldUnload;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** A game bridge with no game behind it: records messages, runs ticks and fires hooks on demand. */
final class FakeBridge implements GameBridge {

    final FakeBlocks blocks = new FakeBlocks();
    final FakeItems items = new FakeItems(this);
    final FakeItems.FakeInventoryHooks inventoryHooks = new FakeItems.FakeInventoryHooks();

    /** Mod entity types the fake game has (ADR-057). */
    final java.util.Set<String> moddedEntityTypes = new java.util.HashSet<>();

    boolean creates(String entityTypeKey) {
        return moddedEntityTypes.contains(entityTypeKey)
                || entityTypeKey.startsWith("minecraft:")
                        && !entityTypeKey.equals("minecraft:player");
    }

    /** A sender that records what it is sent. */
    static class FakeSender implements CommandSenderBridge {
        final String name;
        final List<String> messages = new CopyOnWriteArrayList<>();

        FakeSender(String name) {
            this.name = name;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void sendMessage(String legacyText) {
            messages.add(legacyText);
        }

        @Override
        public void sendComponent(String componentJson) {
            messages.add("json:" + componentJson);
        }

        @Override
        public boolean hasPermission(String permission) {
            return true;
        }
    }

    static final class FakePlayer extends FakeWorlds.FakeLiving implements PlayerBridge {
        // ADR-072: kept as the platform keeps them.
        final FakeClient client = new FakeClient();

        @Override
        public Optional<dev.brms.eris.bridge.ClientBridge> client() {
            return Optional.of(client);
        }

        volatile boolean sprinting = false;

        @Override
        public boolean isSprinting() {
            return sprinting;
        }

        @Override
        public void setSprinting(boolean value) {
            sprinting = value;
        }

        volatile java.util.OptionalDouble healthScale = java.util.OptionalDouble.empty();

        @Override
        public java.util.OptionalDouble healthScale() {
            return healthScale;
        }

        @Override
        public void setHealthScale(java.util.OptionalDouble value) {
            healthScale = value;
        }

        volatile int sleepTicks = 0;

        @Override
        public int sleepTicks() {
            return sleepTicks;
        }

        volatile int clientViewDistance = 2;

        @Override
        public int clientViewDistance() {
            return clientViewDistance;
        }

        volatile Optional<String> clientBrand = Optional.empty();

        @Override
        public Optional<String> clientBrand() {
            return clientBrand;
        }

        volatile Optional<dev.brms.eris.bridge.ResourcePackStatus.Status> packAnswer =
                Optional.empty();

        @Override
        public Optional<dev.brms.eris.bridge.ResourcePackStatus.Status> resourcePackStatus() {
            return packAnswer;
        }

        volatile Optional<dev.brms.eris.bridge.LocationRecord> lastDeathPoint = Optional.empty();

        @Override
        public Optional<dev.brms.eris.bridge.LocationRecord> lastDeathPoint() {
            return lastDeathPoint;
        }

        @Override
        public void setLastDeathPoint(dev.brms.eris.bridge.LocationRecord place) {
            lastDeathPoint = Optional.ofNullable(place);
        }

        final java.util.Map<String, Integer> itemCooldowns =
                new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public int itemCooldown(String itemKey) {
            return itemCooldowns.getOrDefault(itemKey, 0);
        }

        @Override
        public void setItemCooldown(String itemKey, int ticks) {
            itemCooldowns.put(itemKey, ticks);
        }

        final java.util.Set<String> recipeBook = new java.util.TreeSet<>();

        @Override
        public List<String> knownRecipes() {
            return List.copyOf(recipeBook);
        }

        @Override
        public int changeRecipes(java.util.Collection<String> keys, boolean known) {
            int changed = 0;
            for (String key : keys) {
                if (known ? recipeBook.add(key) : recipeBook.remove(key)) {
                    changed++;
                }
            }
            return changed;
        }

        /** The entities with a rule of their own for this player. */
        final java.util.Map<UUID, Boolean> entityRules =
                new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public boolean canSeeEntity(dev.brms.eris.bridge.EntityBridge entity) {
            return entityRules.getOrDefault(entity.uuid(), entity.isVisibleByDefault());
        }

        @Override
        public void setCanSeeEntity(dev.brms.eris.bridge.EntityBridge entity, boolean canSee) {
            entityRules.put(entity.uuid(), canSee);
        }

        final java.util.Set<UUID> unlisted = java.util.concurrent.ConcurrentHashMap.newKeySet();

        @Override
        public boolean isListed(PlayerBridge other) {
            return !unlisted.contains(other.uuid());
        }

        @Override
        public void setListed(PlayerBridge other, boolean listed) {
            if (listed) {
                unlisted.remove(other.uuid());
            } else {
                unlisted.add(other.uuid());
            }
        }

        // ADR-072, piece B1: the actions the binding asks for, noted in order.
        final List<String> actions = new CopyOnWriteArrayList<>();
        volatile Optional<dev.brms.eris.bridge.BlockCoord> lying = Optional.empty();
        volatile float attackStrength = 0.25f;
        volatile Optional<GameModeKind> previousMode = Optional.empty();
        volatile Optional<dev.brms.eris.bridge.EntityBridge> watched = Optional.empty();

        @Override
        public float attackStrength(float ticksAhead) {
            actions.add("strength " + ticksAhead);
            return attackStrength;
        }

        @Override
        public float attackPeriod() {
            return 12.5f;
        }

        @Override
        public Optional<dev.brms.eris.bridge.ItemUse> itemUse() {
            return Optional.of(new dev.brms.eris.bridge.ItemUse(false, 1, 2));
        }

        @Override
        public boolean isBlocking() {
            return true;
        }

        @Override
        public Optional<GameModeKind> previousGameMode() {
            return previousMode;
        }

        @Override
        public Optional<dev.brms.eris.bridge.BlockCoord> bed() {
            return lying;
        }

        @Override
        public boolean sleepAt(int x, int y, int z, boolean force) {
            game.requireMain("player sleep");
            actions.add("sleep " + x + " " + y + " " + z + " " + force);
            return true;
        }

        @Override
        public boolean isSleeping() {
            return lying.isPresent();
        }

        @Override
        public void wakeUp(boolean setRespawnPoint) {
            actions.add("wake " + setRespawnPoint);
        }

        @Override
        public boolean breakBlock(int x, int y, int z) {
            game.requireMain("player block break");
            actions.add("break " + x + " " + y + " " + z);
            return true;
        }

        @Override
        public boolean dropHeld(boolean all) {
            game.requireMain("player item drop");
            actions.add("drop " + all);
            return true;
        }

        @Override
        public Optional<dev.brms.eris.bridge.EntityBridge> spectated() {
            return watched;
        }

        @Override
        public void setSpectated(dev.brms.eris.bridge.EntityBridge entity) {
            watched = Optional.ofNullable(entity);
        }

        @Override
        public void giveLevels(int levels) {
            game.requireMain("player experience");
            level += levels;
        }

        /** The game's curve. */
        @Override
        public int experienceToNextLevel() {
            game.requireMain("player experience");
            if (level >= 30) {
                return 112 + (level - 30) * 9;
            }
            return level >= 15 ? 37 + (level - 15) * 5 : 7 + level * 2;
        }

        @Override
        public long idleMillis() {
            return 1500;
        }

        @Override
        public void lookAt(dev.brms.eris.bridge.Vec3d place, boolean fromEyes) {
            actions.add("look " + place.x() + " " + place.y() + " " + place.z() + " " + fromEyes);
        }

        @Override
        public void saveData() {
            actions.add("save");
        }

        /** A player has no pickup switch of its own. */
        @Override
        public java.util.Optional<Boolean> canPickUpItems() {
            return java.util.Optional.empty();
        }

        @Override
        public void playLevelEvent(LocationRecord at, int eventId, int data) {
            levelEvents.add(new LevelEvent(at, eventId, data, -1));
        }

        final List<List<dev.brms.eris.bridge.ProfileProperty>> profileWrites =
                new CopyOnWriteArrayList<>();

        @Override
        public void setProfileProperties(List<dev.brms.eris.bridge.ProfileProperty> properties) {
            profileWrites.add(List.copyOf(properties));
            // As on the platform, the write changes the profile a connected player has.
            if (game != null && game.online.contains(this)) {
                game.profiles.profiles.put(
                        uuid(), new dev.brms.eris.bridge.ProfileData(uuid(), name(), properties));
            }
        }

        /** The origin of each two-argument profile write (ADR-035 Amendment A). */
        final List<String> profileOrigins = new CopyOnWriteArrayList<>();

        @Override
        public void setProfileProperties(
                List<dev.brms.eris.bridge.ProfileProperty> properties, String origin) {
            profileOrigins.add(String.valueOf(origin));
            setProfileProperties(properties);
        }

        /** The values of each health packet the binding asked for (ADR-035 Amendment C). */
        record HealthUpdate(double health, int foodLevel, float saturation) {}

        final List<HealthUpdate> healthUpdates = new CopyOnWriteArrayList<>();

        /** The channels this fake client registered (ADR-037). */
        final java.util.Set<String> pluginChannels =
                new java.util.concurrent.ConcurrentHashMap<String, Boolean>().keySet(true);

        /** The plugin messages the binding sent, as {@code channel + ":" + length}. */
        final List<String> pluginMessages = new CopyOnWriteArrayList<>();

        @Override
        public boolean sendPluginMessage(String channel, byte[] data) {
            if (!pluginChannels.contains(channel)
                    || game.pluginMessaging.reserved.contains(channel)) {
                return false;
            }
            pluginMessages.add(channel + ":" + data.length);
            return true;
        }

        @Override
        public java.util.Set<String> pluginChannels() {
            return java.util.Set.copyOf(pluginChannels);
        }

        @Override
        public void sendHealthUpdate(double health, int foodLevel, float saturation) {
            game.requireMain("player health update");
            healthUpdates.add(new HealthUpdate(health, foodLevel, saturation));
        }

        /** ADR-066: the particles sent to this player only. */
        final List<dev.brms.eris.bridge.ParticleBurst> particles = new CopyOnWriteArrayList<>();

        @Override
        public void spawnParticles(dev.brms.eris.bridge.ParticleBurst burst) {
            game.requireMain("player particle spawn");
            particles.add(burst);
        }

        /** The books the binding opened for this player (ADR-022 Amendment H). */
        final List<ItemSnapshot> books = new CopyOnWriteArrayList<>();

        @Override
        public void openBook(ItemSnapshot book) {
            game.requireMain("player open book");
            books.add(book);
        }

        /** What the binding asked this player to see, in order; radius is -1 for a player. */
        record LevelEvent(LocationRecord at, int eventId, int data, int radius) {}

        final List<LevelEvent> levelEvents = new CopyOnWriteArrayList<>();

        final List<String> messages = new CopyOnWriteArrayList<>();
        final String name;
        volatile GameModeKind gameMode = GameModeKind.SURVIVAL;
        volatile int food = 20;
        volatile float saturation = 5f;
        volatile boolean allowFlight;
        volatile boolean flying;
        volatile String kicked;
        volatile LocationRecord bed;

        FakePlayer(String name) {
            super(
                    "minecraft:player",
                    UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    new LocationRecord("minecraft:overworld", 0.5, 64, 0.5, 0f, 0f));
            this.name = name;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void sendMessage(String legacyText) {
            messages.add(legacyText);
        }

        @Override
        public void sendComponent(String componentJson) {
            messages.add("json:" + componentJson);
        }

        @Override
        public boolean hasPermission(String permission) {
            return true;
        }

        @Override
        public GameModeKind gameMode() {
            return gameMode;
        }

        @Override
        public void setGameMode(GameModeKind mode) {
            game.requireMain("player game mode");
            this.gameMode = mode;
        }

        @Override
        public int foodLevel() {
            return food;
        }

        @Override
        public void setFoodLevel(int level) {
            game.requireMain("player food level");
            this.food = level;
        }

        @Override
        public float saturation() {
            return saturation;
        }

        @Override
        public void setSaturation(float saturation) {
            game.requireMain("player saturation");
            this.saturation = saturation;
        }

        @Override
        public boolean allowFlight() {
            return allowFlight;
        }

        @Override
        public void setAllowFlight(boolean allow) {
            game.requireMain("player allow flight");
            this.allowFlight = allow;
        }

        @Override
        public boolean isFlying() {
            return flying;
        }

        @Override
        public void setFlying(boolean flying) {
            game.requireMain("player flying");
            this.flying = flying;
        }

        @Override
        public void kick(String legacyReason) {
            game.requireMain("player kick");
            this.kicked = legacyReason;
        }

        @Override
        public Optional<LocationRecord> respawnPoint() {
            game.requireMain("player respawn point");
            return Optional.ofNullable(bed);
        }

        // Presentation records for the Player basics (ADR-022).
        final List<String> titles = new CopyOnWriteArrayList<>();
        final List<String> sounds = new CopyOnWriteArrayList<>();
        volatile String tabHeader;
        volatile String tabFooter;
        volatile String tabName;
        volatile float walkSpeed = 0.2f;
        volatile float flySpeed = 0.1f;
        volatile float exp;
        volatile int level;
        volatile int totalExperience;
        volatile int experienceCooldown;

        @Override
        public int experienceCooldown() {
            return experienceCooldown;
        }

        @Override
        public void setExperienceCooldown(int ticks) {
            game.requireMain("experience cooldown");
            experienceCooldown = ticks;
        }

        /** The experience calls (ADR-055); mending takes {@link #mendingUses} points. */
        final List<String> experienceCalls = new java.util.concurrent.CopyOnWriteArrayList<>();

        volatile int mendingUses;

        @Override
        public void giveExperience(int points) {
            experienceCalls.add("give " + points);
        }

        @Override
        public int applyMending(int points) {
            experienceCalls.add("mend " + points);
            return points - Math.min(points, mendingUses);
        }

        volatile float exhaustion;
        final java.util.Set<UUID> hidden = java.util.concurrent.ConcurrentHashMap.newKeySet();
        volatile java.net.InetSocketAddress address =
                new java.net.InetSocketAddress("127.0.0.1", 25565);
        volatile String locale = "en_us";
        final List<String> chats = new CopyOnWriteArrayList<>();
        final Map<String, Integer> stats = new ConcurrentHashMap<>();
        volatile Long clientTime;
        volatile boolean clientTimeFixed;
        volatile Boolean clientWeather;
        volatile LocationRecord compass;
        final List<String> workstations = new CopyOnWriteArrayList<>();
        volatile int commandUpdates;

        final List<String> blockChanges = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public void sendBlockChange(String worldKey, int x, int y, int z, String state) {
            blockChanges.add(worldKey + " " + x + "," + y + "," + z + " " + state);
        }

        @Override
        public void sendTitle(String title, String subtitle, int fadeIn, int stay, int fadeOut) {
            game.requireMain("player title");
            titles.add(title + "|" + subtitle + "|" + fadeIn + "," + stay + "," + fadeOut);
        }

        @Override
        public void clearTitle(boolean reset) {
            game.requireMain("player title");
            titles.add(reset ? "reset" : "hide");
        }

        /** The presentation calls of ADR-056, in order. */
        final List<String> presentation = new CopyOnWriteArrayList<>();

        private void presented(String operation, String call) {
            game.requireMain(operation);
            presentation.add(call);
        }

        @Override
        public void sendActionBar(String componentJson) {
            presented("player action bar", "bar " + componentJson);
        }

        @Override
        public void setTitleTimes(int fadeIn, int stay, int fadeOut) {
            presented("player title", "times " + fadeIn + "," + stay + "," + fadeOut);
        }

        @Override
        public void sendTitleComponent(String componentJson) {
            presented("player title", "title " + componentJson);
        }

        @Override
        public void sendSubtitleComponent(String componentJson) {
            presented("player title", "subtitle " + componentJson);
        }

        /** The seed of each sound, in the order of {@code sounds}. */
        final List<Long> seeds = new CopyOnWriteArrayList<>();

        /** The emitter of each sound that follows an entity. */
        final List<dev.brms.eris.bridge.EntityBridge> emitters = new CopyOnWriteArrayList<>();

        /** The place of each sound at a position. */
        final List<LocationRecord> places = new CopyOnWriteArrayList<>();

        @Override
        public void playSound(
                LocationRecord at,
                String soundKey,
                String category,
                float volume,
                float pitch,
                long seed) {
            game.requireMain("player sound");
            sounds.add(soundKey + "|" + category + "|" + volume + "|" + pitch);
            places.add(at);
            seeds.add(seed);
        }

        @Override
        public void playSound(
                dev.brms.eris.bridge.EntityBridge emitter,
                String soundKey,
                String category,
                float volume,
                float pitch,
                long seed) {
            game.requireMain("player sound");
            sounds.add(soundKey + "|" + category + "|" + volume + "|" + pitch);
            emitters.add(emitter);
            seeds.add(seed);
        }

        @Override
        public void stopSound(String soundKey, String category) {
            game.requireMain("player sound");
            sounds.add("stop " + soundKey + "|" + category);
        }

        @Override
        public void setTabListComponents(String header, String footer) {
            game.requireMain("player tab list");
            if (!game.online.contains(this)) {
                return; // no connection yet, as McPlayer
            }
            tabHeader = header;
            tabFooter = footer;
        }

        @Override
        public Optional<String> tabListName() {
            return Optional.ofNullable(tabName);
        }

        @Override
        public void setTabListName(String name) {
            game.requireMain("player tab list");
            tabName = name;
        }

        @Override
        public float walkSpeed() {
            return walkSpeed;
        }

        @Override
        public void setWalkSpeed(float speed) {
            game.requireMain("player walk speed");
            walkSpeed = speed;
        }

        @Override
        public float flySpeed() {
            return flySpeed;
        }

        @Override
        public void setFlySpeed(float speed) {
            game.requireMain("player fly speed");
            flySpeed = speed;
        }

        @Override
        public float exp() {
            return exp;
        }

        @Override
        public void setExp(float progress) {
            game.requireMain("player experience");
            exp = progress;
        }

        @Override
        public int level() {
            return level;
        }

        @Override
        public void setLevel(int level) {
            game.requireMain("player experience");
            this.level = level;
        }

        @Override
        public int totalExperience() {
            return totalExperience;
        }

        @Override
        public void setTotalExperience(int points) {
            game.requireMain("player experience");
            totalExperience = points;
        }

        @Override
        public void setExhaustion(float exhaustion) {
            game.requireMain("player exhaustion");
            this.exhaustion = exhaustion;
        }

        @Override
        public boolean canSee(PlayerBridge other) {
            return !hidden.contains(other.uuid());
        }

        @Override
        public void setCanSee(PlayerBridge other, boolean canSee) {
            game.requireMain("player visibility");
            if (canSee) {
                hidden.remove(other.uuid());
            } else {
                hidden.add(other.uuid());
            }
        }

        @Override
        public Optional<java.net.InetSocketAddress> address() {
            return Optional.ofNullable(address);
        }

        @Override
        public String locale() {
            return locale;
        }

        @Override
        public void chat(String message) {
            game.requireMain("player chat");
            chats.add(message);
        }

        @Override
        public void updateCommands() {
            game.requireMain("player commands");
            commandUpdates++;
        }

        @Override
        public int statistic(String statTypeKey, String valueKey) {
            return stats.getOrDefault(statTypeKey + "/" + valueKey, 0);
        }

        @Override
        public void setStatistic(String statTypeKey, String valueKey, int value) {
            game.requireMain("player statistic");
            stats.put(statTypeKey + "/" + valueKey, value);
        }

        @Override
        public void setClientTime(long dayTime, boolean fixed) {
            game.requireMain("player time");
            clientTime = dayTime;
            clientTimeFixed = fixed;
        }

        @Override
        public void resetClientTime() {
            game.requireMain("player time");
            clientTime = null;
        }

        @Override
        public void setClientWeather(boolean raining) {
            game.requireMain("player weather");
            clientWeather = raining;
        }

        @Override
        public void resetClientWeather() {
            game.requireMain("player weather");
            clientWeather = null;
        }

        @Override
        public void setCompassTarget(LocationRecord target) {
            game.requireMain("player compass");
            compass = target;
        }

        @Override
        public LocationRecord compassTarget() {
            return compass != null ? compass : location();
        }

        @Override
        public void setRespawnPoint(LocationRecord at, boolean force) {
            game.requireMain("player respawn point");
            bed = at;
        }

        @Override
        public boolean openWorkstation(String menuTypeKey, String legacyTitle) {
            game.requireMain("player open workstation");
            workstations.add(menuTypeKey + "|" + legacyTitle);
            return true;
        }

        private FakeItems.FakeInventory inventory;
        private FakeItems.FakeInventory ender;
        volatile int held;
        volatile ItemSnapshot cursor = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        volatile OpenView view = new OpenView(Optional.empty(), "Crafting", null);
        volatile String lastTitle;
        volatile boolean refuseOpen;

        @Override
        public synchronized InventoryBridge inventory() {
            if (inventory == null) {
                inventory = new FakeItems.FakeInventory(game, 41, null);
                inventory.holder = this;
            }
            return inventory;
        }

        @Override
        public synchronized InventoryBridge enderChest() {
            if (ender == null) {
                ender = new FakeItems.FakeInventory(game, 27, "minecraft:generic_9x3");
                ender.holder = this;
            }
            return ender;
        }

        @Override
        public int heldSlot() {
            return held;
        }

        @Override
        public void setHeldSlot(int slot) {
            game.requireMain("player held slot");
            held = slot;
        }

        @Override
        public ItemSnapshot cursorItem() {
            return cursor;
        }

        @Override
        public void setCursorItem(ItemSnapshot stack) {
            cursor = stack;
        }

        volatile FakeItems.FakeInventory craftingGrid;

        @Override
        public synchronized Optional<InventoryBridge> craftingGrid() {
            if (craftingGrid == null) {
                craftingGrid = new FakeItems.FakeInventory(game, 5, "minecraft:crafting");
                craftingGrid.holder = this;
            }
            return Optional.of(craftingGrid);
        }

        @Override
        public OpenView openView() {
            return view;
        }

        @Override
        public boolean open(InventoryBridge container, String legacyTitle) {
            game.requireMain("player open inventory");
            if (refuseOpen) {
                return false;
            }
            lastTitle = legacyTitle;
            view =
                    new OpenView(
                            Optional.of(container),
                            legacyTitle,
                            container.menuTypeKey().orElse(null));
            ((FakeItems.FakeInventory) container).viewers.add(this);
            InventoryOpen payload = new InventoryOpen(this, container, legacyTitle);
            game.inventoryHooks.open.fire(payload);
            if (payload.cancelled()) {
                closeInventory();
            }
            return true;
        }

        @Override
        public void closeInventory() {
            closeInventory(InventoryClose.Reason.PLUGIN);
        }

        @Override
        public void closeInventory(InventoryClose.Reason reason) {
            OpenView old = view;
            // As the platform: a teleport's close leaves the own screen alone.
            if (reason == InventoryClose.Reason.TELEPORT
                    && old.top().isEmpty()
                    && old.menuTypeKey() == null) {
                return;
            }
            view = new OpenView(Optional.empty(), "Crafting", null);
            old.top().ifPresent(top -> ((FakeItems.FakeInventory) top).viewers.remove(this));
            game.inventoryHooks.close.fire(new InventoryClose(this, old.top(), reason));
        }

        @Override
        public void updateInventory() {}
    }

    /** The plugin-messaging channel (ADR-037): what the binding told it, and the hooks to fire. */
    static final class FakePluginMessaging implements dev.brms.eris.bridge.PluginMessagingBridge {
        final FakeHook<dev.brms.eris.bridge.PluginMessageIn> inbound = new FakeHook<>();
        final FakeHook<dev.brms.eris.bridge.PluginChannelChange> change = new FakeHook<>();
        volatile java.util.Set<String> incoming = java.util.Set.of();
        final List<java.util.Set<String>> updates = new CopyOnWriteArrayList<>();

        /** Wire ids the fake platform owns (a mod registered them). */
        final java.util.Set<String> reserved = java.util.concurrent.ConcurrentHashMap.newKeySet();

        @Override
        public boolean isReserved(String channel) {
            return reserved.contains(channel);
        }

        @Override
        public void updateIncomingChannels(java.util.Set<String> channels) {
            incoming = java.util.Set.copyOf(channels);
            updates.add(incoming);
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.PluginMessageIn> inbound() {
            return inbound;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.PluginChannelChange> channelChange() {
            return change;
        }
    }

    @Override
    public dev.brms.eris.bridge.PluginMessagingBridge pluginMessaging() {
        return pluginMessaging;
    }

    @Override
    public dev.brms.eris.bridge.Scoreboards scoreboards() {
        return scoreboards;
    }

    @Override
    public dev.brms.eris.bridge.BossBars bossBars() {
        return bossBars;
    }

    static final class FakeHook<E> implements HookPoint<E> {
        private record Entry<E>(
                Consumer<? super E> handler, java.util.function.BooleanSupplier wantsCancelled) {}

        private final List<Entry<E>> entries = new CopyOnWriteArrayList<>();

        @Override
        public Subscription subscribe(
                Consumer<? super E> handler, java.util.function.BooleanSupplier wantsCancelled) {
            Entry<E> entry = new Entry<>(handler, wantsCancelled);
            entries.add(entry);
            return () -> entries.remove(entry);
        }

        @Override
        public boolean wantsCancelled() {
            for (Entry<E> entry : entries) {
                if (entry.wantsCancelled().getAsBoolean()) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean hasSubscribers() {
            return !entries.isEmpty();
        }

        /**
         * Delivers {@code event} as {@code SimpleHookPoint.fire} does: a vetoed payload reaches
         * only the subscribers whose supplier answers true.
         */
        void fire(E event) {
            boolean vetoed = event instanceof dev.brms.eris.bridge.Vetoable v && v.vetoed();
            for (Entry<E> entry : entries) {
                if (!vetoed || entry.wantsCancelled().getAsBoolean()) {
                    entry.handler().accept(event);
                }
            }
        }
    }

    private final Thread mainThread = Thread.currentThread();
    private final List<Runnable> tickSubscribers = new CopyOnWriteArrayList<>();
    private long ticks;

    final FakePermissions permissions = new FakePermissions();
    final FakeDirectory directory = new FakeDirectory(this, permissions);
    final FakeProfiles profiles = new FakeProfiles(this);
    final FakeServerInfo serverInfo = new FakeServerInfo(this);
    final FakeSender console = new FakeSender("CONSOLE");
    final FakeWorlds worlds = new FakeWorlds(this);
    private final List<Runnable> nextTick = new CopyOnWriteArrayList<>();
    final List<FakePlayer> online = new ArrayList<>();
    final Map<String, CommandHandler> commands = new ConcurrentHashMap<>();

    /** The labels of every command registration, as each call named them. */
    final List<List<String>> commandRegistrations = new CopyOnWriteArrayList<>();

    final FakePluginMessaging pluginMessaging = new FakePluginMessaging();
    final FakeHook<dev.brms.eris.bridge.ProjectileHit> projectileHit = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityShootBow> shootBow = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.PotionSplash> potionSplash = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.LingeringSplash> lingeringSplash = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.PortalTravel> portalTravel = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.PortalCreate> portalCreate = new FakeHook<>();
    final FakeHook<PlayerJoin> join = new FakeHook<>();
    final FakeHook<PlayerQuit> quit = new FakeHook<>();
    final FakeHook<PlayerChat> chat = new FakeHook<>();
    final FakeHook<PlayerChangedWorld> changedWorld = new FakeHook<>();
    final FakeHook<PlayerRespawn> respawn = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.PlayerSpawnLocation> spawnLocation = new FakeHook<>();
    final FakeHook<PlayerPreLogin> preLogin = new FakeHook<>();
    final FakeHook<PlayerLogin> login = new FakeHook<>();
    final FakeHook<PlayerKick> kick = new FakeHook<>();
    final FakeHook<PlayerMove> move = new FakeHook<>(); // ADR-030 track 3
    final FakeHook<dev.brms.eris.bridge.PlayerBucket> bucket = new FakeHook<>(); // ADR-039
    final FakeHook<dev.brms.eris.bridge.PlayerCommand> command = new FakeHook<>(); // ADR-039 T5
    final FakeHook<WorldLoad> worldLoad = new FakeHook<>();
    final FakeHook<WorldUnload> worldUnload = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.WeatherChange> weather = new FakeHook<>(); // ADR-050
    final FakeHook<dev.brms.eris.bridge.LightningStrike> lightning = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityCombust> combust = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityTame> tame = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityConversion> convert = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.CreeperPower> creeperPower = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityTarget> target = new FakeHook<>(); // ADR-052
    final FakeBossBars bossBars = new FakeBossBars(this); // ADR-053
    final FakeScoreboards scoreboards = new FakeScoreboards(this); // ADR-058
    final FakeHook<EntitySpawn> entitySpawn = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.HangingPlace> hangingPlace = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.HangingBreak> hangingBreak = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.VehicleDamage> vehicleDamage = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.VehicleDestroy> vehicleDestroy = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityMount> entityMount = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.VehicleMove> vehicleMove = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityDismount> entityDismount = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.ObjectDamage> objectDamage = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityBlockChange> changeBlock = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityBlockUse> useBlock = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityBlockForm> formBlock = new FakeHook<>();
    // ADR-043
    final FakeHook<dev.brms.eris.bridge.GameModeChange> gameModeChange = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.FoodChange> foodChange = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.HealthRegain> regainHealth = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.ItemConsume> consume = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.BedEnter> bedEnter = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.BedLeave> bedLeave = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EntityShear> shear = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.PlayerFish> fish = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.EggThrow> eggThrow = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.LecternTake> lecternTake = new FakeHook<>();
    final FakeHook<EntityDeath> entityDeath = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.PlayerDeath> playerDeath = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.ItemMerge> itemMerge = new FakeHook<>(); // ADR-044
    final FakeHook<dev.brms.eris.bridge.ItemDespawn> itemDespawn = new FakeHook<>();
    final FakeHook<EntityTeleport> entityTeleport = new FakeHook<>();
    final FakeEventContracts.FakeChunkHooks chunksHooks = new FakeEventContracts.FakeChunkHooks();
    final FakeEventContracts.FakeBorderHooks bordersHooks =
            new FakeEventContracts.FakeBorderHooks();
    final FakeEventContracts.FakeRaidHooks raidsHooks = new FakeEventContracts.FakeRaidHooks();
    final FakeHook<dev.brms.eris.bridge.ServerPing> serverPing = new FakeHook<>();
    final FakeEventContracts.FakeServerHooks serverHooks = new FakeEventContracts.FakeServerHooks();
    final FakeEventContracts.FakeProfilesHooks profilesHooks =
            new FakeEventContracts.FakeProfilesHooks();
    final FakeEventContracts.FakeRecipes recipes = new FakeEventContracts.FakeRecipes();
    final FakeHook<dev.brms.eris.bridge.WorldSaving> worldSave = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.TimeSkip> timeSkip = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.SpawnChanged> spawnChange = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.GameRuleChange> gameRule = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.LootFill> loot = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.WorldGameEvent> gameEvent = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.VehicleTick> vehicleTick = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.VehicleHitEntity> vehicleHitEntity = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.VehicleHitBlock> vehicleHitBlock = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.Suggestions> suggestions = new FakeHook<>();
    final FakeHook<dev.brms.eris.bridge.UnknownCommand> unknownCommand = new FakeHook<>();

    void tick(int count) {
        for (int i = 0; i < count; i++) {
            ticks++;
            List<Runnable> due = List.copyOf(nextTick);
            nextTick.clear();
            due.forEach(Runnable::run);
            tickSubscribers.forEach(Runnable::run);
        }
    }

    /** Runs {@code task} at the start of the next tick, on the main thread. */
    void later(Runnable task) {
        nextTick.add(task);
    }

    /** Fails like the platform's thread guard when not on the main thread. */
    void requireMain(String operation) {
        if (Thread.currentThread() != mainThread) {
            throw new IllegalStateException("Asynchronous " + operation + "!");
        }
    }

    FakePlayer connect(String name) {
        FakePlayer player = new FakePlayer(name);
        player.game = this;
        worlds.world(player.location().worldKey()).entities.add(player);
        online.add(player);
        directory.known(player.uuid(), name);
        join.fire(new PlayerJoin(player));
        return player;
    }

    boolean dispatch(CommandSenderBridge sender, String line) {
        String[] parts = line.split(" ");
        CommandHandler handler = commands.get(parts[0]);
        if (handler == null) {
            return false;
        }
        String[] args = java.util.Arrays.copyOfRange(parts, 1, parts.length);
        return handler.execute(sender, parts[0], args);
    }

    @Override
    public PermissionsBridge permissions() {
        return permissions;
    }

    @Override
    public OfflinePlayerDirectory offlinePlayers() {
        return directory;
    }

    @Override
    public ProfileBridge profiles() {
        return profiles;
    }

    @Override
    public ServerInfoBridge serverInfo() {
        return serverInfo;
    }

    @Override
    public String serverName() {
        return "Eris";
    }

    @Override
    public String minecraftVersion() {
        return "1.21.1";
    }

    @Override
    public String serverVersion() {
        return "test";
    }

    @Override
    public List<PlayerBridge> onlinePlayers() {
        return List.copyOf(online);
    }

    @Override
    public Optional<PlayerBridge> player(UUID uuid) {
        return online.stream()
                .filter(p -> p.uuid().equals(uuid))
                .map(p -> (PlayerBridge) p)
                .findFirst();
    }

    @Override
    public CommandSenderBridge console() {
        return console;
    }

    /** Labels the fake game owns (ADR-034): the owner answered by {@code ownerOf}. */
    final Map<String, dev.brms.eris.bridge.CommandOwner> gameCommands = new ConcurrentHashMap<>();

    /**
     * Vanilla aliases: label to the root they redirect to (Paper's {@code tell} to {@code msg}).
     */
    final Map<String, String> redirects = new ConcurrentHashMap<>();

    /** Every {@code dispatch} the binding handed to the game: sender, line. */
    final List<Object[]> dispatched = new CopyOnWriteArrayList<>();

    /** Every {@code senderOf} the binding asked for (ADR-034 Amendment B). */
    final List<dev.brms.eris.bridge.EntityBridge> senderRequests = new CopyOnWriteArrayList<>();

    /** The senders {@code senderOf} built, in order: one fresh sender per call. */
    final List<FakeSender> builtSenders = new CopyOnWriteArrayList<>();

    /** When false, {@code senderOf} keeps the contract default (unsupported). */
    volatile boolean supportsSenderOf = true;

    final SimpleHookPoint<dev.brms.eris.bridge.PlayerLocaleChange> localeChange =
            new SimpleHookPoint<>("player.localeChange", System.getLogger("fake"));

    final SimpleHookPoint<dev.brms.eris.bridge.PlayerTabComplete> tabComplete =
            new SimpleHookPoint<>("player.tabComplete", System.getLogger("fake"));

    /** What {@code selectEntities} answers. */
    final List<dev.brms.eris.bridge.EntityBridge> selected = new CopyOnWriteArrayList<>();

    /** What {@code feedbackSender} built. */
    final List<FakeSender> feedbackSenders = new CopyOnWriteArrayList<>();

    /** Every {@code selectEntities}: sender, selector. */
    final List<Object[]> selections = new CopyOnWriteArrayList<>();

    /** The console, RCON and command block hook of ADR-067. */
    final SimpleHookPoint<dev.brms.eris.bridge.ServerCommand> serverCommandHook =
            new SimpleHookPoint<>("command.server", System.getLogger("fake"));

    @Override
    public dev.brms.eris.bridge.RecipeDirectory recipes() {
        return recipes;
    }

    @Override
    public CommandBridge commands() {
        return new CommandBridge() {
            @Override
            public HookPoint<dev.brms.eris.bridge.UnknownCommand> unknownCommand() {
                return unknownCommand;
            }

            @Override
            public dev.brms.eris.bridge.HookPoint<dev.brms.eris.bridge.ServerCommand>
                    serverCommand() {
                return serverCommandHook;
            }

            @Override
            public List<dev.brms.eris.bridge.EntityBridge> selectEntities(
                    dev.brms.eris.bridge.CommandSenderBridge sender, String selector) {
                selections.add(new Object[] {sender, selector});
                return new ArrayList<>(selected);
            }

            @Override
            public Subscription register(
                    String name, List<String> aliases, CommandHandler handler) {
                List<String> labels = new ArrayList<>(List.of(name));
                labels.addAll(aliases);
                commandRegistrations.add(labels);
                commands.putIfAbsent(name, handler);
                aliases.forEach(alias -> commands.putIfAbsent(alias, handler));
                return () -> {
                    commands.remove(name, handler);
                    aliases.forEach(alias -> commands.remove(alias, handler));
                };
            }

            @Override
            public java.util.Optional<CommandSenderBridge> feedbackSender(
                    java.util.function.Consumer<String> receiver) {
                FakeSender built =
                        new FakeSender("feedback") {
                            @Override
                            public void sendComponent(String componentJson) {
                                receiver.accept(componentJson);
                            }
                        };
                feedbackSenders.add(built);
                return java.util.Optional.of(built);
            }

            @Override
            public boolean dispatch(CommandSenderBridge sender, String commandLine) {
                dispatched.add(new Object[] {sender, commandLine});
                return gameCommands.containsKey(commandLine.split(" ")[0]);
            }

            @Override
            public CommandSenderBridge senderOf(dev.brms.eris.bridge.EntityBridge entity) {
                if (!supportsSenderOf) {
                    return CommandBridge.super.senderOf(entity);
                }
                senderRequests.add(entity);
                FakeSender built = new FakeSender("entity-" + builtSenders.size());
                builtSenders.add(built);
                return built;
            }

            @Override
            public dev.brms.eris.bridge.CommandOwner ownerOf(String label) {
                dev.brms.eris.bridge.CommandOwner game = gameCommands.get(label);
                if (game != null) {
                    return game;
                }
                return commands.containsKey(label)
                        ? dev.brms.eris.bridge.CommandOwner.PLUGIN
                        : dev.brms.eris.bridge.CommandOwner.NONE;
            }

            @Override
            public String permissionTarget(String label) {
                String bare = label.startsWith("minecraft:") ? label.substring(10) : label;
                return redirects.getOrDefault(bare, bare);
            }

            @Override
            public java.util.Set<String> rootLabels() {
                java.util.Set<String> labels = new java.util.HashSet<>(gameCommands.keySet());
                labels.addAll(commands.keySet());
                return labels;
            }

            @Override
            public CommandSenderBridge proxied(
                    CommandSenderBridge caller, CommandSenderBridge callee) {
                return callee;
            }
        };
    }

    // One instance, as the platform's: dispatch asks it for the thread on every event.
    private final TickSource tickSource = newTickSource();

    @Override
    public TickSource ticks() {
        return tickSource;
    }

    private TickSource newTickSource() {
        return new TickSource() {
            @Override
            public Subscription subscribe(Runnable onTick) {
                tickSubscribers.add(onTick);
                return () -> tickSubscribers.remove(onTick);
            }

            @Override
            public long currentTick() {
                return ticks;
            }

            @Override
            public boolean isMainThread() {
                return Thread.currentThread() == mainThread;
            }
        };
    }

    @Override
    public PlayerHooks hooks() {
        return blocks.adr071.new PlayerBase() {
            @Override
            public HookPoint<dev.brms.eris.bridge.Suggestions> suggestions() {
                return suggestions;
            }

            @Override
            public HookPoint<PlayerJoin> join() {
                return join;
            }

            @Override
            public HookPoint<PlayerQuit> quit() {
                return quit;
            }

            @Override
            public HookPoint<PlayerChat> chat() {
                return chat;
            }

            @Override
            public HookPoint<PlayerChangedWorld> changedWorld() {
                return changedWorld;
            }

            @Override
            public HookPoint<PlayerRespawn> respawn() {
                return respawn;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerSpawnLocation> spawnLocation() {
                return spawnLocation;
            }

            @Override
            public HookPoint<PlayerPreLogin> preLogin() {
                return preLogin;
            }

            @Override
            public HookPoint<PlayerLogin> login() {
                return login;
            }

            @Override
            public HookPoint<PlayerKick> kick() {
                return kick;
            }

            @Override
            public HookPoint<PlayerMove> move() { // ADR-030 track 3
                return move;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerBucket> bucket() {
                return bucket;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.GameModeChange> gameModeChange() {
                return gameModeChange;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.FoodChange> foodChange() {
                return foodChange;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ItemConsume> consume() {
                return consume;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BedEnter> bedEnter() {
                return bedEnter;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BedLeave> bedLeave() {
                return bedLeave;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.LecternTake> lecternTake() {
                return lecternTake;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EggThrow> eggThrow() {
                return eggThrow;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerFish> fish() {
                return fish;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerCommand> command() {
                return command;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerLocaleChange> localeChange() {
                return localeChange;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerTabComplete> tabComplete() {
                return tabComplete;
            }
        };
    }

    @Override
    public WorldDirectory worlds() {
        return worlds;
    }

    @Override
    public WorldHooks worldHooks() {
        return new WorldHooks() {
            @Override
            public HookPoint<dev.brms.eris.bridge.WorldSaving> save() {
                return worldSave;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.TimeSkip> timeSkip() {
                return timeSkip;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.SpawnChanged> spawnChange() {
                return spawnChange;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.GameRuleChange> gameRule() {
                return gameRule;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.LootFill> loot() {
                return loot;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.WorldGameEvent> gameEvent() {
                return gameEvent;
            }

            @Override
            public dev.brms.eris.bridge.ChunkHooks chunks() {
                return chunksHooks;
            }

            @Override
            public dev.brms.eris.bridge.BorderHooks border() {
                return bordersHooks;
            }

            @Override
            public dev.brms.eris.bridge.RaidHooks raids() {
                return raidsHooks;
            }

            @Override
            public HookPoint<WorldLoad> load() {
                return worldLoad;
            }

            @Override
            public HookPoint<WorldUnload> unload() {
                return worldUnload;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.WeatherChange> weather() {
                return weather;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.LightningStrike> lightning() {
                return lightning;
            }

            @Override
            public dev.brms.eris.bridge.PortalHooks portals() {
                return blocks.adr071.new PortalBase() {
                    @Override
                    public HookPoint<dev.brms.eris.bridge.PortalTravel> travel() {
                        return portalTravel;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.PortalCreate> create() {
                        return portalCreate;
                    }
                };
            }
        };
    }

    @Override
    public EntityHooks entityHooks() {
        return blocks.adr071.new EntityBase() {
            @Override
            public HookPoint<EntitySpawn> spawn() {
                return entitySpawn;
            }

            @Override
            public dev.brms.eris.bridge.ProjectileHooks projectiles() {
                return blocks.adr071.new ProjectileBase() {
                    @Override
                    public HookPoint<dev.brms.eris.bridge.ProjectileHit> hit() {
                        return projectileHit;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityShootBow> shootBow() {
                        return shootBow;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.PotionSplash> potionSplash() {
                        return potionSplash;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.LingeringSplash> lingeringSplash() {
                        return lingeringSplash;
                    }
                };
            }

            @Override
            public HookPoint<EntityDeath> death() {
                return entityDeath;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerDeath> playerDeath() {
                return playerDeath;
            }

            @Override
            public HookPoint<EntityTeleport> teleport() {
                return entityTeleport;
            }

            @Override
            public dev.brms.eris.bridge.VehicleHooks vehicles() {
                return new dev.brms.eris.bridge.VehicleHooks() {
                    @Override
                    public HookPoint<dev.brms.eris.bridge.VehicleTick> tick() {
                        return vehicleTick;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.VehicleHitEntity> hitEntity() {
                        return vehicleHitEntity;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.VehicleHitBlock> hitBlock() {
                        return vehicleHitBlock;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.VehicleDamage> damage() {
                        return vehicleDamage;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.VehicleDestroy> destroy() {
                        return vehicleDestroy;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.VehicleMove> move() {
                        return vehicleMove;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityMount> mount() {
                        return entityMount;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityDismount> dismount() {
                        return entityDismount;
                    }
                };
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.HangingPlace> hangingPlace() {
                return hangingPlace;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.HangingBreak> hangingBreak() {
                return hangingBreak;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.HealthRegain> regainHealth() {
                return regainHealth;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityShear> shear() {
                return shear;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ObjectDamage> objectDamage() {
                return objectDamage;
            }

            @Override
            public dev.brms.eris.bridge.EntityWorldHooks entityWorld() {
                return new dev.brms.eris.bridge.EntityWorldHooks() {
                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityBlockChange> changeBlock() {
                        return changeBlock;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityBlockUse> useBlock() {
                        return useBlock;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityBlockForm> formBlock() {
                        return formBlock;
                    }
                };
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ItemMerge> itemMerge() {
                return itemMerge;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ItemDespawn> itemDespawn() {
                return itemDespawn;
            }

            @Override
            public dev.brms.eris.bridge.EntityStateHooks entityState() {
                return new dev.brms.eris.bridge.EntityStateHooks() {
                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityCombust> combust() {
                        return combust;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityTame> tame() {
                        return tame;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityConversion> convert() {
                        return convert;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.CreeperPower> creeperPower() {
                        return creeperPower;
                    }

                    @Override
                    public HookPoint<dev.brms.eris.bridge.EntityTarget> target() {
                        return target;
                    }
                };
            }
        };
    }

    @Override
    public dev.brms.eris.bridge.BlockBridge blocks() {
        return blocks;
    }

    @Override
    public ItemBridge items() {
        return items;
    }

    @Override
    public InventoryHooks inventoryHooks() {
        return inventoryHooks;
    }
}
