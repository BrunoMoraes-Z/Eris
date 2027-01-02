// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.EnchantmentInfo;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityTypeInfo;
import dev.brms.eris.bridge.HeldSlotChange;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryClick;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.InventoryHooks;
import dev.brms.eris.bridge.InventoryOpen;
import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemTypeInfo;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A fake item registry and containers for the binding tests: the vanilla enchantments Paper's
 * {@code Enchantment} constants need, a few vanilla items and one modded item ({@code mod:widget}).
 * Component values are kept as given (SNBT), which is all the binding reads.
 */
final class FakeItems implements ItemBridge {
    /** The facts of the entity types a test sets; a key it does not set has none. */
    final Map<String, EntityTypeInfo> entityTypes = new ConcurrentHashMap<>();

    @Override
    public Optional<EntityTypeInfo> entityType(String key) {
        return Optional.ofNullable(entityTypes.get(key));
    }

    @Override
    public int itemRawId(String itemKey) {
        return itemKey.equals("minecraft:music_disc_13")
                ? 1000
                : itemKey.startsWith("minecraft:") ? 7 : -1;
    }

    static final String MODDED = "mod:widget";

    /** Potion keys asked for, in order. */
    final List<String> potionReads = new java.util.concurrent.CopyOnWriteArrayList<>();

    @Override
    public Optional<List<EffectInfo>> potionEffects(String potionKey) {
        potionReads.add(potionKey);
        return Optional.ofNullable(
                switch (potionKey) {
                    case "minecraft:water" -> List.of();
                    case "minecraft:long_swiftness" -> List.of(effect("speed", 9600, 0));
                    case "minecraft:strong_healing" -> List.of(effect("instant_health", 1, 1));
                    case "minecraft:strong_turtle_master" ->
                            List.of(effect("slowness", 400, 5), effect("resistance", 400, 3));
                    case "minecraft:luck" -> List.of(effect("luck", -1, 0));
                    case "minecraft:mundane" ->
                            List.of(effect("speed", 20, 0), effect("instant_damage", 1, 0));
                    default -> null;
                });
    }

    private static EffectInfo effect(String key, int duration, int amplifier) {
        return new EffectInfo("minecraft:" + key, duration, amplifier, false, true, true);
    }

    private final FakeBridge game;
    private final Map<String, ItemTypeInfo> items = new LinkedHashMap<>();
    private final List<String> enchantments =
            Arrays.asList(
                    "protection",
                    "fire_protection",
                    "feather_falling",
                    "blast_protection",
                    "projectile_protection",
                    "respiration",
                    "aqua_affinity",
                    "thorns",
                    "depth_strider",
                    "frost_walker",
                    "binding_curse",
                    "sharpness",
                    "smite",
                    "bane_of_arthropods",
                    "knockback",
                    "fire_aspect",
                    "looting",
                    "sweeping_edge",
                    "efficiency",
                    "silk_touch",
                    "unbreaking",
                    "fortune",
                    "power",
                    "punch",
                    "flame",
                    "infinity",
                    "luck_of_the_sea",
                    "lure",
                    "loyalty",
                    "impaling",
                    "riptide",
                    "channeling",
                    "multishot",
                    "quick_charge",
                    "piercing",
                    "density",
                    "breach",
                    "wind_burst",
                    "mending",
                    "vanishing_curse",
                    "soul_speed",
                    "swift_sneak");

    FakeItems(FakeBridge game) {
        this.game = game;
        add("minecraft:stone", 64, 0, "minecraft:stone");
        add("minecraft:diamond", 64, 0, null);
        add("minecraft:saddle", 1, 0, null);
        add("minecraft:cod_bucket", 1, 0, null);
        add("minecraft:salmon_bucket", 1, 0, null);
        add("minecraft:tropical_fish_bucket", 1, 0, null);
        add("minecraft:pufferfish_bucket", 1, 0, null);
        add("minecraft:tadpole_bucket", 1, 0, null);
        add("minecraft:fire_charge", 1, 0, null);
        add("minecraft:stick", 64, 0, null);
        add("minecraft:diamond_sword", 1, 1561, null);
        add("minecraft:ender_pearl", 16, 0, null);
        add("minecraft:structure_void", 64, 0, "minecraft:structure_void");
        add("minecraft:debug_stick", 1, 0, null);
        add("minecraft:music_disc_13", 1, 0, null);
        add("minecraft:melon", 64, 0, "minecraft:melon");
        add("minecraft:netherite_ingot", 64, 0, null);
        add(MODDED, 16, 0, null);
    }

    void add(String key, int stack, int damage, String block) {
        items.put(
                key, new ItemTypeInfo(key, stack, damage, block, "item." + key.replace(':', '.')));
    }

    /** Registries a test fills itself, or makes throw (ADR-057). */
    final java.util.Map<String, java.util.function.Supplier<List<String>>> registries =
            new java.util.HashMap<>();

    /** Runs at each registry key list and enchantment lookup, with the id or key asked. */
    java.util.function.Consumer<String> onLookup = asked -> {};

    @Override
    public List<String> keys(String registryId) {
        onLookup.accept(registryId);
        if (registries.containsKey(registryId)) {
            return registries.get(registryId).get();
        }
        if (ITEMS.equals(registryId)) {
            return new ArrayList<>(items.keySet());
        }
        if (BLOCKS.equals(registryId)) {
            List<String> blocks = new ArrayList<>(game.blocks.keys());
            blocks.add("minecraft:structure_void");
            return blocks;
        }
        if ("minecraft:banner_pattern".equals(registryId)) {
            return java.util.stream.Stream.of(
                            "base",
                            "square_bottom_left",
                            "square_bottom_right",
                            "square_top_left",
                            "square_top_right",
                            "stripe_bottom",
                            "stripe_top",
                            "stripe_left",
                            "stripe_right",
                            "stripe_center",
                            "stripe_middle",
                            "stripe_downright",
                            "stripe_downleft",
                            "small_stripes",
                            "cross",
                            "straight_cross",
                            "triangle_bottom",
                            "triangle_top",
                            "triangles_bottom",
                            "triangles_top",
                            "diagonal_left",
                            "diagonal_up_right",
                            "diagonal_up_left",
                            "diagonal_right",
                            "circle",
                            "rhombus",
                            "half_vertical",
                            "half_horizontal",
                            "half_vertical_right",
                            "half_horizontal_bottom",
                            "border",
                            "curly_border",
                            "creeper",
                            "gradient",
                            "gradient_up",
                            "bricks",
                            "skull",
                            "flower",
                            "mojang",
                            "globe",
                            "piglin",
                            "flow",
                            "guster")
                    .map(name -> "minecraft:" + name)
                    .toList();
        }
        if ("minecraft:damage_type".equals(registryId)) {
            return List.of(
                    "minecraft:in_fire",
                    "minecraft:campfire",
                    "minecraft:lightning_bolt",
                    "minecraft:on_fire",
                    "minecraft:lava",
                    "minecraft:hot_floor",
                    "minecraft:in_wall",
                    "minecraft:cramming",
                    "minecraft:drown",
                    "minecraft:starve",
                    "minecraft:cactus",
                    "minecraft:fall",
                    "minecraft:fly_into_wall",
                    "minecraft:out_of_world",
                    "minecraft:generic",
                    "minecraft:magic",
                    "minecraft:wither",
                    "minecraft:dragon_breath",
                    "minecraft:dry_out",
                    "minecraft:sweet_berry_bush",
                    "minecraft:freeze",
                    "minecraft:stalagmite",
                    "minecraft:falling_block",
                    "minecraft:falling_anvil",
                    "minecraft:falling_stalactite",
                    "minecraft:sting",
                    "minecraft:mob_attack",
                    "minecraft:mob_attack_no_aggro",
                    "minecraft:player_attack",
                    "minecraft:arrow",
                    "minecraft:trident",
                    "minecraft:mob_projectile",
                    "minecraft:spit",
                    "minecraft:fireworks",
                    "minecraft:fireball",
                    "minecraft:unattributed_fireball",
                    "minecraft:wither_skull",
                    "minecraft:thrown",
                    "minecraft:indirect_magic",
                    "minecraft:thorns",
                    "minecraft:explosion",
                    "minecraft:player_explosion",
                    "minecraft:sonic_boom",
                    "minecraft:bad_respawn_point",
                    "minecraft:outside_border",
                    "minecraft:generic_kill",
                    "minecraft:wind_charge");
        }
        if ("minecraft:villager_profession".equals(registryId)) {
            return java.util.stream.Stream.of(
                            "none",
                            "armorer",
                            "butcher",
                            "cartographer",
                            "cleric",
                            "farmer",
                            "fisherman",
                            "fletcher",
                            "leatherworker",
                            "librarian",
                            "mason",
                            "nitwit",
                            "shepherd",
                            "toolsmith",
                            "weaponsmith")
                    .map(name -> "minecraft:" + name)
                    .toList();
        }
        if ("minecraft:villager_type".equals(registryId)) {
            return java.util.stream.Stream.of(
                            "desert", "jungle", "plains", "savanna", "snow", "swamp", "taiga")
                    .map(name -> "minecraft:" + name)
                    .toList();
        }
        if ("minecraft:mob_effect".equals(registryId)) {
            return List.of(
                    "minecraft:speed",
                    "minecraft:slowness",
                    "minecraft:haste",
                    "minecraft:mining_fatigue",
                    "minecraft:strength",
                    "minecraft:instant_health",
                    "minecraft:instant_damage",
                    "minecraft:jump_boost",
                    "minecraft:nausea",
                    "minecraft:regeneration",
                    "minecraft:resistance",
                    "minecraft:fire_resistance",
                    "minecraft:water_breathing",
                    "minecraft:invisibility",
                    "minecraft:blindness",
                    "minecraft:night_vision",
                    "minecraft:hunger",
                    "minecraft:weakness",
                    "minecraft:poison",
                    "minecraft:wither",
                    "minecraft:health_boost",
                    "minecraft:absorption",
                    "minecraft:saturation",
                    "minecraft:glowing",
                    "minecraft:levitation",
                    "minecraft:luck",
                    "minecraft:unluck",
                    "minecraft:slow_falling",
                    "minecraft:conduit_power",
                    "minecraft:dolphins_grace",
                    "minecraft:bad_omen",
                    "minecraft:hero_of_the_village",
                    "minecraft:darkness",
                    "minecraft:trial_omen",
                    "minecraft:raid_omen",
                    "minecraft:wind_charged",
                    "minecraft:weaving",
                    "minecraft:oozing",
                    "minecraft:infested");
        }
        if (MENUS.equals(registryId)) {
            List<String> menus = new ArrayList<>();
            for (int rows = 1; rows <= 6; rows++) {
                menus.add("minecraft:generic_9x" + rows);
            }
            for (String name :
                    List.of(
                            "generic_3x3",
                            "crafter_3x3",
                            "anvil",
                            "beacon",
                            "blast_furnace",
                            "brewing_stand",
                            "crafting",
                            "enchantment",
                            "furnace",
                            "grindstone",
                            "hopper",
                            "lectern",
                            "loom",
                            "merchant",
                            "shulker_box",
                            "smithing",
                            "smoker",
                            "cartography_table",
                            "stonecutter")) {
                menus.add("minecraft:" + name);
            }
            return menus;
        }
        if (ENCHANTMENTS.equals(registryId)) {
            return enchantments.stream().map(name -> "minecraft:" + name).toList();
        }
        return List.of();
    }

    /** Data tags a test sets, by tag key; they come before the fixed ones. */
    final java.util.Map<String, List<String>> tags = new java.util.HashMap<>();

    @Override
    public Optional<List<String>> tagValues(String registryId, String tagKey) {
        if (tags.containsKey(tagKey)) {
            return Optional.of(tags.get(tagKey));
        }
        if ("minecraft:music_discs".equals(tagKey)) {
            return Optional.of(List.of("minecraft:music_disc_13"));
        }
        if ("minecraft:planks".equals(tagKey)) {
            // A tag a mod added its own block to.
            return Optional.of(List.of("minecraft:oak_planks", "examplemod:maple_planks"));
        }
        return "minecraft:logs".equals(tagKey)
                ? Optional.of(List.of("minecraft:stone"))
                : Optional.empty();
    }

    @Override
    public List<String> tagKeys(String registryId) {
        return List.of("minecraft:logs", "minecraft:planks", "minecraft:music_discs");
    }

    @Override
    public Optional<ItemTypeInfo> item(String key) {
        return Optional.ofNullable(items.get(key));
    }

    @Override
    public Optional<EnchantmentInfo> enchantment(String key) {
        onLookup.accept(key);
        if (!key.startsWith("minecraft:") || !enchantments.contains(key.substring(10))) {
            return Optional.empty();
        }
        int max = key.endsWith("mending") || key.endsWith("silk_touch") ? 1 : 5;
        return Optional.of(
                new EnchantmentInfo(key, max, 1, "enchantment." + key.replace(':', '.')));
    }

    @Override
    public Optional<ItemSnapshot> newStack(String itemKey, int count) {
        return items.containsKey(itemKey)
                ? Optional.of(ItemSnapshot.of(itemKey, count))
                : Optional.empty();
    }

    @Override
    public ItemSnapshot parse(String text) {
        int bracket = text.indexOf('[');
        String key = bracket < 0 ? text : text.substring(0, bracket);
        if (key.indexOf(':') < 0) {
            key = "minecraft:" + key;
        }
        if (!items.containsKey(key)) {
            throw new IllegalArgumentException("Unknown item " + key);
        }
        ItemSnapshot parsed = ItemSnapshot.of(key, 1);
        if (bracket < 0) {
            return parsed;
        }
        // One component is enough for the tests: {@code [name=value]} or {@code [!name]}.
        String component = text.substring(bracket + 1, text.length() - 1);
        if (component.startsWith("!")) {
            return parsed.withoutComponent(component.substring(1), true);
        }
        int equals = component.indexOf('=');
        return parsed.withComponent(
                component.substring(0, equals), component.substring(equals + 1));
    }

    @Override
    public String toSnbt(ItemSnapshot stack) {
        return stack.typeKey()
                + "|"
                + stack.count()
                + "|"
                + new java.util.TreeMap<>(stack.set())
                + "|"
                + new java.util.TreeSet<>(stack.removed());
    }

    @Override
    public Optional<ItemSnapshot> fromSnbt(String snbt) {
        if (snbt.startsWith("{id:")) {
            // The probe of PaperMetaFormat: the game refuses what names "absent:".
            return snbt.contains("absent:")
                    ? Optional.empty()
                    : Optional.of(ItemSnapshot.of("minecraft:stone", 1));
        }
        String[] parts = snbt.split("\\|", 4);
        if (parts.length != 4 || !items.containsKey(parts[0])) {
            return Optional.empty();
        }
        Map<String, String> set = new LinkedHashMap<>();
        String body = parts[2].substring(1, parts[2].length() - 1);
        if (!body.isEmpty()) {
            for (String entry : body.split(", (?=minecraft:|mod:)")) {
                int eq = entry.indexOf('=');
                set.put(entry.substring(0, eq), entry.substring(eq + 1));
            }
        }
        return Optional.of(
                new ItemSnapshot(
                        parts[0], Integer.parseInt(parts[1]), set, java.util.Set.of(), null));
    }

    @Override
    public boolean sameItemAndComponents(ItemSnapshot a, ItemSnapshot b) {
        return a.similarTo(b);
    }

    @Override
    public InventoryBridge createContainer(int size) {
        game.requireMain("inventory create");
        if (size <= 0 || size > 54 || size % 9 != 0) {
            throw new IllegalArgumentException("Size must be a multiple of 9: " + size);
        }
        return new FakeInventory(game, size, "minecraft:generic_9x" + size / 9);
    }

    @Override
    public Optional<InventoryBridge> createContainer(String menuTypeKey) {
        return switch (menuTypeKey) {
            case "minecraft:hopper" -> Optional.of(new FakeInventory(game, 5, menuTypeKey));
            case "minecraft:generic_3x3" -> Optional.of(new FakeInventory(game, 9, menuTypeKey));
            default -> Optional.empty();
        };
    }

    @Override
    public Object nativeHandle(ItemSnapshot stack) {
        return stack;
    }

    @Override
    public ItemSnapshot snapshotOfHandle(Object nativeStack) {
        return (ItemSnapshot) nativeStack;
    }

    @Override
    public boolean applyToHandle(Object nativeStack, ItemSnapshot stack) {
        return false;
    }

    final List<ItemSnapshot> dropped = new ArrayList<>();

    @Override
    public Optional<EntityBridge> dropItem(LocationRecord at, ItemSnapshot stack) {
        dropped.add(stack);
        return Optional.empty();
    }

    @Override
    public Optional<ItemSnapshot> entityItem(EntityBridge itemEntity) {
        if (itemEntity instanceof FakeItemEntity item) {
            return Optional.of(item.stack);
        }
        return itemEntity instanceof FakeFrameEntity frame
                ? Optional.of(frame.stack)
                : Optional.empty();
    }

    @Override
    public Optional<ItemSnapshot> thrownItem(EntityBridge projectile) {
        return projectile instanceof FakeWorlds.FakeEntity entity
                ? Optional.ofNullable(entity.thrown)
                : Optional.empty();
    }

    @Override
    public void setEntityItem(EntityBridge itemEntity, ItemSnapshot stack) {
        if (itemEntity instanceof FakeItemEntity item) {
            item.stack = stack;
        }
    }

    @Override
    public int pickupDelay(EntityBridge itemEntity) {
        return itemEntity instanceof FakeItemEntity item ? item.delay : 0;
    }

    @Override
    public void setPickupDelay(EntityBridge itemEntity, int ticks) {
        if (itemEntity instanceof FakeItemEntity item) {
            item.delay = ticks;
        }
    }

    /** An item frame, empty until a test fills it. */
    static final class FakeFrameEntity extends FakeWorlds.FakeEntity {
        volatile ItemSnapshot stack = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);

        FakeFrameEntity(FakeBridge game, String type, LocationRecord at) {
            super(game, type, at);
        }
    }

    /** A dropped item. */
    static final class FakeItemEntity extends FakeWorlds.FakeEntity {
        volatile ItemSnapshot stack;
        volatile int delay = 10;

        FakeItemEntity(FakeBridge game, ItemSnapshot stack) {
            super(
                    game,
                    "minecraft:item",
                    new LocationRecord("minecraft:overworld", 0, 64, 0, 0, 0));
            this.stack = stack;
        }
    }

    /** A container of stack objects ({@link FakeSlots}), equal only to itself. */
    static final class FakeInventory implements InventoryBridge {
        /** As the platform: a player's crafting grid is equal across sessions of one player. */
        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            return other instanceof FakeInventory grid
                    && isGrid()
                    && grid.isGrid()
                    && holder.uuid().equals(grid.holder.uuid());
        }

        @Override
        public int hashCode() {
            return isGrid() ? holder.uuid().hashCode() : System.identityHashCode(this);
        }

        private boolean isGrid() {
            return "minecraft:crafting".equals(menu) && slots.size() == 5 && holder != null;
        }

        private final FakeBridge game;
        private final FakeSlots slots;
        private final String menu;
        final List<PlayerBridge> viewers = new ArrayList<>();
        volatile PlayerBridge holder;
        volatile FakeEventContracts.FakeAnvilState anvil;
        volatile FakeEventContracts.FakeMerchant merchant;
        volatile FakeEventContracts.FakeEnchantState enchanting;
        volatile String recipeKey;

        FakeInventory(FakeBridge game, int size, String menu) {
            this.game = game;
            this.slots = new FakeSlots(game, size);
            this.menu = menu;
        }

        @Override
        public int size() {
            return slots.size();
        }

        /** The stack objects, for a test that plays the game or a mod. */
        FakeSlots slots() {
            return slots;
        }

        @Override
        public ItemSnapshot get(int slot) {
            game.requireMain("inventory get");
            return slots.get(slot);
        }

        @Override
        public LiveStack live(int slot) {
            game.requireMain("inventory live");
            return slots.live(slot);
        }

        @Override
        public LiveStack peekLive(int slot) {
            game.requireMain("inventory peek live");
            return slots.live(slot);
        }

        @Override
        public void set(int slot, ItemSnapshot stack) {
            game.requireMain("inventory set");
            slots.set(slot, stack);
        }

        @Override
        public int maxStackSize() {
            return 64;
        }

        @Override
        public Optional<String> menuTypeKey() {
            return Optional.ofNullable(menu);
        }

        @Override
        public Optional<EntityBridge> holderEntity() {
            return Optional.ofNullable(holder);
        }

        @Override
        public Optional<LocationRecord> holderBlock() {
            return Optional.empty();
        }

        @Override
        public List<PlayerBridge> viewers() {
            return List.copyOf(viewers);
        }

        @Override
        public void clear() {
            slots.clear();
        }

        @Override
        public Optional<dev.brms.eris.bridge.AnvilState> anvil() {
            return Optional.ofNullable(anvil);
        }

        @Override
        public Optional<dev.brms.eris.bridge.MerchantBridge> merchant() {
            return Optional.ofNullable(merchant);
        }

        @Override
        public Optional<dev.brms.eris.bridge.EnchantState> enchanting() {
            return Optional.ofNullable(enchanting);
        }

        @Override
        public Optional<String> recipeKey() {
            return Optional.ofNullable(recipeKey);
        }

        @Override
        public Object nativeHandle() {
            return this;
        }
    }

    /** Hook points the tests fire by hand. */
    static final class FakeInventoryHooks implements InventoryHooks {
        final FakeBridge.FakeHook<InventoryOpen> open = new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<InventoryClose> close = new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<InventoryClick> click = new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.InventoryDrag> drag =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.InventoryCreative> creative =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<ItemDrop> drop = new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<ItemPickup> pickup = new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<HeldSlotChange> held = new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.ArrowPickup> arrowPickup =
                new FakeBridge.FakeHook<>(); // ADR-067
        final FakeBridge.FakeHook<dev.brms.eris.bridge.InventoryMove> move =
                new FakeBridge.FakeHook<>(); // ADR-039
        final FakeBridge.FakeHook<dev.brms.eris.bridge.InventoryPickup> pickupItem =
                new FakeBridge.FakeHook<>();

        final FakeEventContracts.FakeMenuHooks menus = new FakeEventContracts.FakeMenuHooks();
        final FakeEventContracts.FakeFurnaceHooks furnaces =
                new FakeEventContracts.FakeFurnaceHooks();

        @Override
        public dev.brms.eris.bridge.MenuHooks menus() {
            return menus;
        }

        @Override
        public dev.brms.eris.bridge.FurnaceHooks furnaces() {
            return furnaces;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.InventoryMove> moveItem() {
            return move;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.InventoryPickup> pickupItem() {
            return pickupItem;
        }

        @Override
        public HookPoint<InventoryOpen> open() {
            return open;
        }

        @Override
        public HookPoint<InventoryClose> close() {
            return close;
        }

        @Override
        public HookPoint<InventoryClick> click() {
            return click;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.InventoryDrag> drag() {
            return drag;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.InventoryCreative> creative() {
            return creative;
        }

        @Override
        public HookPoint<ItemDrop> drop() {
            return drop;
        }

        @Override
        public HookPoint<ItemPickup> pickup() {
            return pickup;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.ArrowPickup> arrowPickup() {
            return arrowPickup;
        }

        @Override
        public HookPoint<HeldSlotChange> heldChange() {
            return held;
        }
    }
}
