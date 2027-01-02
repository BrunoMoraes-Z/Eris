// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SkullType;
import org.bukkit.block.Banner;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.EndGateway;
import org.bukkit.block.Hopper;
import org.bukkit.block.Sign;
import org.bukkit.block.Skull;
import org.bukkit.block.TileState;
import org.bukkit.block.TrialSpawner;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ShieldMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The persistent data container of signs, chests and hoppers over the bridge (ADR-019 Amendment A).
 * {@code BlockEntityDataFacadeTest} of the facade module runs every case again with the CraftBukkit
 * state classes.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"}) // the calls plugins still make
class BlockEntityDataTest {

    private static final String AT = "3,70,3";

    final FakeBridge game = new FakeBridge();
    private PaperBinding binding;

    PaperBinding binding(Path tmp) throws IOException {
        return new PaperBinding(
                game,
                getClass().getClassLoader(),
                Files.createDirectories(tmp.resolve("plugins")),
                System.getLogger("eris-test"));
    }

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        game.blocks.add("trapped_chest", Map.of(), false, true, true, true, "minecraft:chest");
        game.blocks.add("oak_hanging_sign", Map.of(), false, false, false, true, "minecraft:stick");
        game.blocks.add("spawner", Map.of(), false, true, false, true, "minecraft:spawner");
        game.blocks.add(
                "player_head",
                Map.of("rotation", List.of("0", "4", "8", "12")),
                false,
                false,
                false,
                true,
                "minecraft:player_head");
        game.blocks.add(
                "skeleton_skull",
                Map.of("rotation", List.of("0", "4", "8", "12")),
                false,
                false,
                false,
                true,
                "minecraft:skeleton_skull");
        game.blocks.add(
                "red_banner",
                Map.of("rotation", List.of("0", "4")),
                false,
                false,
                false,
                true,
                "minecraft:red_banner");
        for (String typed : List.of("end_gateway", "trial_spawner")) {
            game.blocks.add(typed, Map.of(), false, false, false, true, "minecraft:stick");
        }
        game.items.add("minecraft:spawner", 64, 0, "minecraft:spawner");
        game.items.add("minecraft:shield", 1, 336, null);
        game.blocks.add(
                "purple_banner",
                Map.of("rotation", List.of("0", "4")),
                false,
                false,
                false,
                true,
                "minecraft:purple_banner");
        game.blocks.add(
                "white_banner",
                Map.of("rotation", List.of("0", "4")),
                false,
                false,
                false,
                true,
                "minecraft:white_banner");
        binding = binding(tmp);
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void emptyWorld() {
        FakeWorlds.FakeWorld world = fake();
        world.blocks.clear();
        world.blockEntities.clear();
        world.blockData.clear();
        world.entityData.clear();
        game.tick(1);
    }

    /** ADR-071 W1: the states the new events demand by type. */
    @Test
    void theEndGatewayAndTrialSpawnerStatesAreTypedAndKeepData() {
        Map<Material, Class<?>> types =
                Map.of(
                        Material.END_GATEWAY,
                        EndGateway.class,
                        Material.TRIAL_SPAWNER,
                        TrialSpawner.class);
        types.forEach((type, api) -> {
            fake().blockData.clear();
            Block block = place(type);
            BlockState state = block.getState();
            assertThat(state).isInstanceOf(api);
            assertThat(block.getState(false)).isInstanceOf(api);
            put(state, "a", type.name());
            state.update();
            assertThat(read(block.getState(), "a")).isEqualTo(type.name());
            block.setType(Material.AIR);
        });
    }

    /** ADR-071 W2: the state the beacon events demand by type. */
    @Test
    void theBeaconStateIsTypedAndKeepsData() {
        fake().blockData.clear();
        Block block = place(Material.BEACON);
        BlockState state = block.getState();
        assertThat(state).isInstanceOf(org.bukkit.block.Beacon.class);
        assertThat(block.getState(false)).isInstanceOf(org.bukkit.block.Beacon.class);
        put(state, "a", "beacon");
        var beacon = (org.bukkit.block.Beacon) state;
        assertThat(beacon.getCustomName()).isNull();
        beacon.setCustomName("Lamp");
        assertThat(((org.bukkit.block.Beacon) state.copy()).getCustomName()).isEqualTo("Lamp");
        state.update();
        assertThat(read(block.getState(), "a")).isEqualTo("beacon");
        block.setType(Material.AIR);
    }

    /** ADR-063 Amendment B: the effects and the lock of a beacon. */
    @Test
    void theBeaconStateCarriesItsLockAndEffects() {
        fake().blockData.clear();
        Block block = place(Material.BEACON);
        var beacon = (org.bukkit.block.Beacon) block.getState();
        assertThat(beacon.isLocked()).isFalse();
        beacon.setLock("secret");
        beacon.setPrimaryEffect(org.bukkit.potion.PotionEffectType.SPEED);
        assertThat(beacon.isLocked()).isTrue();
        assertThat(beacon.getLock()).isEqualTo("secret");
        assertThat(beacon.getPrimaryEffect().getType())
                .isEqualTo(org.bukkit.potion.PotionEffectType.SPEED);
        assertThat(beacon.getSecondaryEffect()).isNull();
        beacon.update();
        var again = (org.bukkit.block.Beacon) block.getState();
        assertThat(again.getLock()).isEqualTo("secret");
        again.setLock(null);
        again.setPrimaryEffect(null);
        again.update();
        var cleared = (org.bukkit.block.Beacon) block.getState();
        assertThat(cleared.isLocked()).isFalse();
        assertThat(cleared.getPrimaryEffect()).isNull();
        block.setType(Material.AIR);
    }

    /** ADR-071 G2: no read of these states throws, but a trial spawner's configurations. */
    @Test
    void theReadsOfTheNewStatesAnswer() throws Exception {
        java.util.List<String> thrown = new java.util.ArrayList<>();
        for (Material material :
                java.util.List.of(Material.BEACON, Material.END_GATEWAY, Material.TRIAL_SPAWNER)) {
            fake().blockData.clear();
            Block block = place(material);
            BlockState state = block.getState();
            for (Class<?> api : state.getClass().getSuperclass().getInterfaces()) {
                for (var method : api.getMethods()) {
                    String declared = method.getDeclaringClass().getSimpleName();
                    boolean own =
                            declared.equals(api.getSimpleName()) || declared.equals("Lockable");
                    if (!own
                            || method.getReturnType() == void.class
                            || method.getName().endsWith("Configuration")
                            || method.getName().startsWith("set")) {
                        continue;
                    }
                    try {
                        method.invoke(state, new Object[method.getParameterCount()]);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        thrown.add(
                                api.getSimpleName() + "#" + method.getName() + " " + e.getCause());
                    }
                }
            }
            block.setType(Material.AIR);
        }
        assertThat(thrown).isEmpty();
    }

    private FakeWorlds.FakeWorld fake() {
        return game.worlds.world("minecraft:overworld");
    }

    private Block place(Material type) {
        Block block = Bukkit.getWorld("world").getBlockAt(3, 70, 3);
        block.setType(type);
        return block;
    }

    private static NamespacedKey key(String name) {
        return new NamespacedKey("test", name);
    }

    private static PersistentDataContainer data(BlockState state) {
        return ((TileState) state).getPersistentDataContainer();
    }

    private static void put(BlockState state, String name, String value) {
        data(state).set(key(name), PersistentDataType.STRING, value);
    }

    private static String read(BlockState state, String name) {
        return data(state).get(key(name), PersistentDataType.STRING);
    }

    private byte[] stored() {
        return fake().blockData.get(AT);
    }

    private static void offThread(Runnable work) throws Exception {
        FutureTask<Void> task = new FutureTask<>(work, null);
        new Thread(task).start();
        task.get();
    }

    private static final List<Material> TYPES =
            List.of(
                    Material.OAK_SIGN,
                    Material.OAK_HANGING_SIGN,
                    Material.CHEST,
                    Material.TRAPPED_CHEST,
                    Material.HOPPER);

    @Test
    void theOwnerASignPluginWritesAndUpdatesIsThereAfterwards() {
        Block block = place(Material.OAK_SIGN);
        Sign sign = (Sign) block.getState();

        put(sign, "owner", "alice");
        assertThat(sign.update()).isTrue();

        assertThat(read(block.getState(), "owner")).isEqualTo("alice");
        assertThat(stored()).isNotEmpty();
    }

    @Test
    void everyTypedStateKeepsItsData() {
        for (Material type : TYPES) {
            fake().blockData.clear();
            Block block = place(type);
            BlockState state = block.getState();
            assertThat(((TileState) state).isSnapshot()).as(type.name()).isTrue();
            put(state, "a", type.name());
            state.update();
            assertThat(read(block.getState(), "a")).isEqualTo(type.name());
            block.setType(Material.AIR);
        }
    }

    @Test
    void aSnapshotWriteWaitsForUpdate() {
        Block block = place(Material.CHEST);
        BlockState state = block.getState();

        put(state, "a", "1");

        assertThat(read(state, "a")).isEqualTo("1");
        assertThat(read(block.getState(), "a")).isNull();
        assertThat(stored()).isNull();
    }

    @Test
    void theLastUpdateWinsAsOnPaper() {
        Block block = place(Material.CHEST);
        BlockState old = block.getState();
        BlockState other = block.getState();
        put(other, "other", "1");
        other.update();

        // Untouched and taken before the other write: Paper replaces the data with the state's.
        old.update();
        assertThat(data(block.getState()).isEmpty()).isTrue();

        BlockState first = block.getState();
        BlockState second = block.getState();
        put(first, "first", "1");
        put(second, "second", "2");
        first.update();
        second.update();
        assertThat(data(block.getState()).getKeys()).containsExactly(key("second"));
    }

    @Test
    void theStateKeepsItsDataAfterTheBlockBrokeAndRestoresItWithForce() {
        Block block = place(Material.HOPPER);
        BlockState state = block.getState();
        put(state, "a", "1");
        state.update();
        BlockState kept = block.getState();

        block.setType(Material.AIR);
        assertThat(read(kept, "a")).isEqualTo("1");
        assertThat(kept.update()).isFalse();
        assertThat(stored()).isNull();

        assertThat(kept.update(true)).isTrue();
        assertThat(read(block.getState(), "a")).isEqualTo("1");

        block.setType(Material.CHEST);
        assertThat(kept.update(false)).isFalse();
        assertThat(stored()).isNull();
        assertThat(kept.update(true)).isTrue();
        assertThat(block.getType()).isEqualTo(Material.HOPPER);
        assertThat(read(block.getState(), "a")).isEqualTo("1");
    }

    @Test
    void aStateSetToAnotherKindWritesNothing() {
        Block block = place(Material.OAK_SIGN);
        BlockState state = block.getState();
        put(state, "a", "1");

        state.setType(Material.CHEST);
        assertThat(state.update(true)).isTrue();

        assertThat(block.getType()).isEqualTo(Material.CHEST);
        assertThat(stored()).isNull();

        block.setType(Material.AIR);
        Block chest = place(Material.CHEST);
        BlockState trapped = chest.getState();
        put(trapped, "a", "1");
        trapped.setType(Material.TRAPPED_CHEST);
        trapped.update(true);
        assertThat(stored()).isNull();
    }

    @Test
    void aWaxedSignTakesTheTextAndTheDataAsOnPaper() {
        Block block = place(Material.OAK_SIGN);
        Sign sign = (Sign) block.getState();
        sign.setWaxed(true);
        sign.update();

        sign = (Sign) block.getState();
        sign.setLine(0, "changed");
        put(sign, "a", "1");
        sign.update();

        Sign read = (Sign) block.getState();
        assertThat(read.getLine(0)).isEqualTo("changed");
        assertThat(read.isWaxed()).isTrue();
        assertThat(read(read, "a")).isEqualTo("1");
    }

    @Test
    void aSpawnerStateEditsOnlyWhatItSetsAndKeepsTheSpawnData() {
        Block block = place(Material.SPAWNER);
        fake().putEntityTags(
                        AT,
                        new java.util.LinkedHashMap<>(
                                Map.of(
                                        "SpawnData",
                                        Map.of(
                                                "entity",
                                                Map.of("id", "minecraft:pig", "Size", 3)))));
        CreatureSpawner state = (CreatureSpawner) block.getState();
        assertThat(state.getSpawnedType()).isEqualTo(EntityType.PIG);

        state.setSpawnedType(EntityType.ZOMBIE);
        state.setDelay(100000);
        assertThat(((CreatureSpawner) block.getState()).getSpawnedType()).isEqualTo(EntityType.PIG);
        assertThat(state.update()).isTrue();

        CreatureSpawner read = (CreatureSpawner) block.getState();
        assertThat(read.getSpawnedType()).isEqualTo(EntityType.ZOMBIE);
        assertThat(read.getDelay()).isEqualTo(32767);
        assertThat(fake().entityTags(AT).get("SpawnData").toString()).contains("Size");

        read.setSpawnedType(null);
        read.update();
        assertThat(((CreatureSpawner) block.getState()).getSpawnedType()).isNull();
        assertThatThrownBy(() -> read.setMaxSpawnDelay(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> read.setSpawnedType(EntityType.UNKNOWN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aLiveSpawnerWritesAtOnceAndACopyDoesNot() {
        Block block = place(Material.SPAWNER);
        CreatureSpawner live = (CreatureSpawner) block.getState(false);
        live.setSpawnCount(9);
        assertThat(((CreatureSpawner) block.getState()).getSpawnCount()).isEqualTo(9);

        CreatureSpawner copy = (CreatureSpawner) live.copy();
        copy.setSpawnCount(1);
        assertThat(((CreatureSpawner) block.getState()).getSpawnCount()).isEqualTo(9);
    }

    @Test
    void aHeadTakesAnOwnerAndRotationAndAnotherSkullNoOwner() {
        Block head = place(Material.PLAYER_HEAD);
        Skull skull = (Skull) head.getState();
        skull.setOwnerProfile(Bukkit.createProfile(new java.util.UUID(1, 2), "eris"));
        skull.setRotation(BlockFace.SOUTH);
        assertThat(skull.update()).isTrue();
        Skull read = (Skull) head.getState();
        assertThat(read.getOwner()).isEqualTo("eris");
        assertThat(read.getRotation()).isEqualTo(BlockFace.SOUTH);
        assertThat(read.getSkullType()).isEqualTo(SkullType.PLAYER);
        read.setOwnerProfile(null);
        read.update();
        assertThat(((Skull) head.getState()).hasOwner()).isFalse();

        fake().entityData.clear();
        Block other = place(Material.SKELETON_SKULL);
        Skull plain = (Skull) other.getState();
        plain.setOwnerProfile(Bukkit.createProfile(new java.util.UUID(1, 2), "eris"));
        plain.update();
        assertThat(((Skull) other.getState()).hasOwner()).isFalse();
    }

    @Test
    void aHeadRefusesAnOwnerTheGameCannotEncode() {
        Block head = place(Material.PLAYER_HEAD);
        Skull skull = (Skull) head.getState();
        assertThat(skull.setOwner("Before")).isTrue();
        assertThat(skull.setOwner("Two Words")).isFalse();
        assertThat(skull.setOwner("Jos\u00e9")).isFalse();
        assertThat(skull.getOwner()).isEqualTo("Before");

        skull.setOwningPlayer(Bukkit.getOfflinePlayer("Two Words"));
        assertThat(skull.getOwner()).isEmpty();
        assertThat(skull.getOwningPlayer()).isNotNull();

        var crowded = Bukkit.createProfile(new java.util.UUID(1, 2), "eris");
        for (int i = 0; i < 16; i++) {
            crowded.setProperty(new com.destroystokyo.paper.profile.ProfileProperty("p" + i, "v"));
        }
        assertThatThrownBy(() ->
                        crowded.setProperty(
                                new com.destroystokyo.paper.profile.ProfileProperty("more", "v")))
                .isInstanceOf(IllegalArgumentException.class);
        var nameless = Bukkit.createProfile((java.util.UUID) null, "x");
        nameless.setName(null);
        assertThatThrownBy(() -> skull.setOwnerProfile(nameless))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(skull.update()).isTrue();
    }

    @Test
    void aBannerKeepsItsPatternsAndItsBaseColourIsTheBlocks() {
        Block block = place(Material.RED_BANNER);
        Banner banner = (Banner) block.getState();
        banner.addPattern(new Pattern(DyeColor.BLUE, PatternType.STRIPE_TOP));
        banner.setBaseColor(DyeColor.YELLOW);
        assertThat(banner.update()).isTrue();

        Banner read = (Banner) block.getState();
        assertThat(read.getBaseColor()).isEqualTo(DyeColor.RED);
        assertThat(read.getPatterns()).hasSize(1);
        read.setPatterns(List.of());
        read.update();
        assertThat(((Banner) block.getState()).numberOfPatterns()).isZero();
    }

    @Test
    void editingListedPatternsNeverTouchesAnUnlistedOne() {
        Block block = place(Material.RED_BANNER);
        Object unlisted = Map.of("color", "red", "pattern", "somemod:swirl");
        Object listed = Map.of("color", "blue", "pattern", "minecraft:stripe_top");
        fake().putEntityTags(
                        AT,
                        new java.util.LinkedHashMap<>(
                                Map.of("patterns", List.of(unlisted, listed))));
        Banner banner = (Banner) block.getState();
        assertThat(banner.numberOfPatterns()).isEqualTo(1);

        banner.setPattern(0, new Pattern(DyeColor.GREEN, PatternType.CROSS));
        banner.update();
        assertThat(fake().entityTags(AT).get("patterns").toString()).contains("somemod:swirl");

        banner = (Banner) block.getState();
        assertThat(banner.removePattern(0).getColor()).isEqualTo(DyeColor.GREEN);
        banner.update();
        assertThat(fake().entityTags(AT).get("patterns").toString()).contains("somemod:swirl");
        Banner last = (Banner) block.getState();
        assertThatThrownBy(() -> last.removePattern(0))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void aSpawnerItemAnswersADetachedStateThatIsSetBack() {
        ItemStack item = new ItemStack(Material.SPAWNER);
        BlockStateMeta meta = (BlockStateMeta) item.getItemMeta();
        CreatureSpawner state = (CreatureSpawner) meta.getBlockState();
        assertThat(state.isPlaced()).isFalse();
        assertThat(state.getDelay()).isEqualTo(20);
        assertThatThrownBy(state::getBlock).isInstanceOf(IllegalStateException.class);
        state.setSpawnedType(EntityType.BLAZE);
        assertThat(((CreatureSpawner) meta.getBlockState()).getSpawnedType()).isNull();

        meta.setBlockState(state);
        item.setItemMeta(meta);
        BlockStateMeta read = (BlockStateMeta) item.getItemMeta();
        assertThat(read.hasBlockState()).isTrue();
        CreatureSpawner got = (CreatureSpawner) read.getBlockState();
        assertThat(got.getSpawnedType()).isEqualTo(EntityType.BLAZE);
        assertThat(((CreatureSpawner) got.copy()).getSpawnedType()).isEqualTo(EntityType.BLAZE);
    }

    @Test
    void aPlacedStateSetOnAnItemTakesItsPluginData() {
        Block block = place(Material.SPAWNER);
        CreatureSpawner placed = (CreatureSpawner) block.getState();
        placed.setSpawnedType(EntityType.PIG);
        put(placed, "a", "1");
        ItemStack item = new ItemStack(Material.SPAWNER);
        BlockStateMeta meta = (BlockStateMeta) item.getItemMeta();
        meta.setBlockState(placed);
        item.setItemMeta(meta);

        BlockState read = ((BlockStateMeta) item.getItemMeta()).getBlockState();
        assertThat(((CreatureSpawner) read).getSpawnedType()).isEqualTo(EntityType.PIG);
        assertThat(read(read, "a")).isEqualTo("1");
    }

    @Test
    void aShieldItemAnswersItsBanner() {
        ItemStack item = new ItemStack(Material.SHIELD);
        BlockStateMeta meta = (BlockStateMeta) item.getItemMeta();
        Banner banner = (Banner) meta.getBlockState();
        banner.setBaseColor(DyeColor.PURPLE);
        banner.addPattern(new Pattern(DyeColor.ORANGE, PatternType.CREEPER));
        meta.setBlockState(banner);
        item.setItemMeta(meta);

        ShieldMeta shield = (ShieldMeta) item.getItemMeta();
        assertThat(shield.getBaseColor()).isEqualTo(DyeColor.PURPLE);
        assertThat(shield.numberOfPatterns()).isEqualTo(1);
        Banner read = (Banner) ((BlockStateMeta) item.getItemMeta()).getBlockState();
        assertThat(read.getBaseColor()).isEqualTo(DyeColor.PURPLE);
    }

    private static final List<Material> TILE_ONLY =
            List.of(Material.OAK_SIGN, Material.PLAYER_HEAD, Material.RED_BANNER, Material.SPAWNER);

    @Test
    void offTheServerThreadTheTypedStatesAreRefusedAsOnPaper() throws Exception {
        for (Material type : TILE_ONLY) {
            fake().entityData.clear();
            Block block = place(type);
            BlockState snapshot = block.getState();
            BlockState live = block.getState(false);
            offThread(() -> {
                for (boolean useSnapshot : new boolean[] {true, false}) {
                    assertThatThrownBy(() -> block.getState(useSnapshot))
                            .as(type + " " + useSnapshot)
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageStartingWith("Tile is null, asynchronous access? ");
                }
                // A snapshot taken on the server thread stays readable and editable.
                read(snapshot);
                assertThatThrownBy(() -> read(live)).isInstanceOf(IllegalStateException.class);
            });
        }
    }

    private static void read(BlockState state) {
        switch (state) {
            case Sign sign -> {
                sign.getLine(0);
                sign.setLine(0, "edited");
            }
            case Skull skull -> skull.hasOwner();
            case Banner banner -> banner.getPatterns();
            case CreatureSpawner spawner -> spawner.getDelay();
            default -> throw new AssertionError("Not a typed state: " + state);
        }
    }

    @Test
    void aCopyOfAStateChangedToAnotherTypedBlockStartsEmpty() {
        for (Material type : TILE_ONLY) {
            fake().entityData.clear();
            BlockState state = place(Material.CHEST).getState();
            state.setType(type);
            BlockState copy = state.copy();
            read(copy);
            assertThat(copy.update(true)).isTrue();
        }
    }

    @Test
    void aCopyHasItsOwnContainer() {
        Block block = place(Material.OAK_SIGN);
        BlockState state = block.getState();
        put(state, "a", "1");

        BlockState copy = state.copy();
        put(copy, "b", "2");
        put(state, "c", "3");

        assertThat(data(copy).getKeys()).containsExactlyInAnyOrder(key("a"), key("b"));
        assertThat(data(state).getKeys()).containsExactlyInAnyOrder(key("a"), key("c"));
        copy.update();
        assertThat(data(block.getState()).getKeys()).containsExactlyInAnyOrder(key("a"), key("b"));

        // The copy of a live state is detached, with the content of that moment.
        BlockState detached = block.getState(false).copy();
        assertThat(((TileState) detached).isSnapshot()).isTrue();
        put(detached, "d", "4");
        assertThat(read(block.getState(), "d")).isNull();
        assertThat(data(detached).getKeys())
                .containsExactlyInAnyOrder(key("a"), key("b"), key("d"));
    }

    @Test
    void aLiveStateReadsAndWritesWithoutUpdate() {
        for (Material type : TYPES) {
            fake().blockData.clear();
            Block block = place(type);
            BlockState live = block.getState(false);
            assertThat(((TileState) live).isSnapshot()).as(type.name()).isFalse();

            put(live, "a", "1");
            assertThat(read(block.getState(), "a")).isEqualTo("1");

            BlockState snapshot = block.getState();
            put(snapshot, "b", "2");
            snapshot.update();
            assertThat(read(live, "b")).isEqualTo("2");

            // update of a live state writes no container of its own.
            live.update();
            assertThat(read(block.getState(), "b")).isEqualTo("2");
            data(live).remove(key("a"));
            data(live).remove(key("b"));
            assertThat(stored()).isNull();
            block.setType(Material.AIR);
        }
    }

    @Test
    void theStatesOfAChunkAndTheHolderOfAnInventoryAreLiveOnRequest() {
        Block block = place(Material.CHEST);
        BlockState live = block.getChunk().getTileEntities(false)[0];
        put(live, "a", "1");
        assertThat(read(block.getState(), "a")).isEqualTo("1");

        BlockState snapshot = block.getChunk().getTileEntities(true)[0];
        put(snapshot, "b", "2");
        assertThat(read(block.getState(), "b")).isNull();

        fake().containers.put(AT, new HopperEventsTest.Box(game, 27));
        var holder = ((Chest) block.getState()).getInventory().getHolder(false);
        put((BlockState) holder, "c", "3");
        assertThat(read(block.getState(), "c")).isEqualTo("3");
    }

    @Test
    void asyncLiveWritesAreQueuedAsWholeOperations() throws Exception {
        Block block = place(Material.CHEST);
        BlockState live = block.getState(false);

        offThread(() -> put(live, "one", "1"));
        offThread(() -> put(live, "two", "2"));
        put(live, "server", "3");
        assertThat(data(live).getKeys()).containsExactly(key("server"));

        game.tick(1);

        assertThat(data(block.getState()).getKeys())
                .containsExactlyInAnyOrder(key("one"), key("two"), key("server"));
    }

    @Test
    void aLiveWriteIsDroppedOnceTheBlockIsOfAnotherKind() throws Exception {
        Block block = place(Material.CHEST);
        BlockState live = block.getState(false);
        offThread(() -> put(live, "a", "1"));

        block.setType(Material.HOPPER);
        game.tick(1);
        put(live, "b", "2");

        assertThat(stored()).isNull();
        assertThat(data(live).isEmpty()).isTrue();
    }

    @Test
    void anAsyncSnapshotWriteStaysOnTheSnapshot() throws Exception {
        Block block = place(Material.CHEST);
        BlockState state = block.getState();

        offThread(() -> put(state, "a", "1"));

        assertThat(read(state, "a")).isEqualTo("1");
        game.tick(1);
        assertThat(stored()).isNull();
    }

    @Test
    void aStateThatReadNoDataNeverWritesAnEmptyContainer() {
        Block block = place(Material.CHEST);
        fake().blockEntities.remove(AT);
        BlockState untouched = block.getState();
        BlockState emptied = block.getState();
        put(emptied, "a", "1");
        data(emptied).remove(key("a"));

        fake().blockEntities.add(AT);
        put(block.getState(false), "real", "1");
        untouched.update();
        emptied.update();
        untouched.copy().update();

        assertThat(read(block.getState(), "real")).isEqualTo("1");
    }

    @Test
    void aStateWithoutABlockEntityWritesWhatAPluginPutIn() {
        Block block = place(Material.CHEST);
        fake().blockEntities.remove(AT);
        BlockState state = block.getState();
        put(state, "a", "1");

        fake().blockEntities.add(AT);
        state.update();

        assertThat(read(block.getState(), "a")).isEqualTo("1");
    }

    @Test
    void bytesThatCannotBeParsedAreNotReplaced() {
        Block block = place(Material.CHEST);
        byte[] unreadable = {10, 0, 0, 99};
        fake().blockData.put(AT, unreadable.clone());
        BlockState state = block.getState();

        assertThatThrownBy(() -> put(state, "a", "1")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> put(block.getState(false), "a", "1"))
                .isInstanceOf(RuntimeException.class);
        state.update();

        assertThat(stored()).isEqualTo(unreadable);
    }

    @Test
    void depthAndStringLimitsHoldOnBothKindsOfState() {
        Block block = place(Material.CHEST);
        for (BlockState state : new BlockState[] {block.getState(), block.getState(false)}) {
            PersistentDataContainer nested = data(state);
            PersistentDataContainer deep = nested.getAdapterContext().newPersistentDataContainer();
            for (int i = 0; i < 127; i++) {
                PersistentDataContainer outer =
                        nested.getAdapterContext().newPersistentDataContainer();
                outer.set(key("in"), PersistentDataType.TAG_CONTAINER, deep);
                deep = outer;
            }
            PersistentDataContainer tooDeep = deep;
            assertThatThrownBy(() ->
                            nested.set(key("deep"), PersistentDataType.TAG_CONTAINER, tooDeep))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("128");
            assertThatThrownBy(() ->
                            nested.set(key("long"), PersistentDataType.STRING, "x".repeat(70_000)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(nested.isEmpty()).isTrue();
        }
        assertThat(stored()).isNull();
    }

    @Test
    void theOtherStatesStayWithoutAContainer() {
        Block block = place(Material.HOPPER);
        assertThat(block.getState()).isInstanceOf(Hopper.class);
        block.setType(Material.STONE);
        assertThat(block.getState()).isNotInstanceOf(TileState.class);
        assertThat(block.getState(false)).isNotInstanceOf(TileState.class);
    }
}
