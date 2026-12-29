// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PistonReaction;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The block half of M3 and the Player basics against a fake bridge (ADR-022): blocks, states, block
 * data, the world functions EssentialsX's safe teleport needs, the block events with cancel, and
 * the Player members of the blocker list.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class BlocksTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin plugin;
    private final List<Event> seen = new ArrayList<>();
    private final Listener listener = new Listener() {};
    private boolean cancelBreaks;
    private boolean cancelPlaces;
    private int expToSet = -1;
    private boolean dropsOff;
    private java.util.function.Consumer<org.bukkit.event.block.BlockDropItemEvent> dropEdit =
            e -> {};

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
        Bukkit.getPluginManager()
                .registerEvent(
                        BlockBreakEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> {
                            BlockBreakEvent e = (BlockBreakEvent) event;
                            seen.add(e);
                            e.setCancelled(cancelBreaks);
                            if (expToSet >= 0) {
                                e.setExpToDrop(expToSet);
                            }
                            e.setDropItems(!dropsOff);
                        },
                        plugin);
        Bukkit.getPluginManager()
                .registerEvent(
                        org.bukkit.event.block.BlockDropItemEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> {
                            seen.add(event);
                            dropEdit.accept((org.bukkit.event.block.BlockDropItemEvent) event);
                        },
                        plugin);
        Bukkit.getPluginManager()
                .registerEvent(
                        BlockPlaceEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> {
                            seen.add(event);
                            ((BlockPlaceEvent) event).setCancelled(cancelPlaces);
                            placeEdit.accept((BlockPlaceEvent) event);
                        },
                        plugin);
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private FakeBridge.FakePlayer fake(String name) {
        return bridge.online.stream()
                .filter(p -> p.name().equals(name))
                .findFirst()
                .orElseGet(() -> bridge.connect(name));
    }

    private Player player(String name) {
        return Bukkit.getPlayer(fake(name).uuid());
    }

    private World overworld() {
        return Bukkit.getWorld("world");
    }

    // --- blocks --------------------------------------------------------------------------------

    @Test
    void readsAndWritesBlocks() {
        Block block = overworld().getBlockAt(5, 70, 5);
        assertThat(block.getType()).isEqualTo(Material.AIR);
        assertThat(block.isEmpty()).isTrue();
        assertThat(overworld().getBlockAt(5, 62, 5).getType()).isEqualTo(Material.STONE);
        assertThat(overworld().getBlockAt(5, 62, 5).isSolid()).isTrue();

        block.setType(Material.OAK_LOG);
        assertThat(block.getType()).isEqualTo(Material.OAK_LOG);
        assertThat(block.getBlockData().getAsString()).isEqualTo("minecraft:oak_log[axis=y]");
        assertThat(block.getRelative(org.bukkit.block.BlockFace.DOWN).getY()).isEqualTo(69);
        assertThat(block.getLocation()).isEqualTo(new Location(overworld(), 5, 70, 5));
        assertThat(block.getState().getType()).isEqualTo(Material.OAK_LOG);
        assertThat(overworld().getBlockAt(new Location(overworld(), 5.9, 70.2, 5.1)))
                .isEqualTo(block);
        block.setType(Material.AIR);
        assertThat(block.getType()).isEqualTo(Material.AIR);
    }

    @Test
    void pistonReactionsFollowTheStateOfTheBlockAndOfTheData() {
        Block block = overworld().getBlockAt(8, 70, 8);
        var answers = bridge.blocks.pistonReactions;
        var expected =
                java.util.Map.of(
                        PistonReaction.NORMAL, PistonMoveReaction.MOVE,
                        PistonReaction.DESTROY, PistonMoveReaction.BREAK,
                        PistonReaction.BLOCK, PistonMoveReaction.BLOCK,
                        PistonReaction.IGNORE, PistonMoveReaction.IGNORE,
                        PistonReaction.PUSH_ONLY, PistonMoveReaction.PUSH_ONLY);
        assertThat(expected).hasSize(PistonReaction.values().length);
        block.setType(Material.STONE);
        BlockData data = block.getBlockData();
        expected.forEach((given, wanted) -> {
            answers.put("minecraft:stone", given);
            assertThat(block.getPistonMoveReaction()).isEqualTo(wanted);
            assertThat(data.getPistonMoveReaction()).isEqualTo(wanted);
        });

        // The block reads the state now at the position, the data keeps its own.
        answers.put("minecraft:stone", PistonReaction.PUSH_ONLY);
        answers.put("minecraft:dirt", PistonReaction.DESTROY);
        block.setType(Material.DIRT);
        assertThat(block.getPistonMoveReaction()).isEqualTo(PistonMoveReaction.BREAK);
        assertThat(data.getPistonMoveReaction()).isEqualTo(PistonMoveReaction.PUSH_ONLY);
        answers.clear();
        block.setType(Material.AIR);
    }

    @Test
    void aStateWithoutAPistonAnswerIsNotMoved() {
        Block block = overworld().getBlockAt(9, 70, 9);
        block.setType(Material.STONE);
        BlockData data = block.getBlockData();
        bridge.blocks.statesWithoutPistonAnswer.add("minecraft:stone");

        assertThat(block.getPistonMoveReaction()).isEqualTo(PistonMoveReaction.BLOCK);
        assertThat(data.getPistonMoveReaction()).isEqualTo(PistonMoveReaction.BLOCK);

        bridge.blocks.statesWithoutPistonAnswer.clear();
        block.setType(Material.AIR);
    }

    @Test
    void aStateSnapshotWritesBackOnlyWhenTheBlockStillMatches() {
        Block block = overworld().getBlockAt(6, 70, 6);
        block.setType(Material.DIRT);
        var state = block.getState();
        state.setType(Material.STONE);
        block.setType(Material.OAK_LOG);
        assertThat(state.update()).isFalse();
        assertThat(block.getType()).isEqualTo(Material.OAK_LOG);
        assertThat(state.update(true)).isTrue();
        assertThat(block.getType()).isEqualTo(Material.STONE);
        block.setType(Material.AIR);
    }

    @Test
    void replacingABlockEntityBlockDropsTheEntity() {
        FakeWorlds.FakeWorld world = bridge.worlds.world("minecraft:overworld");
        Block chest = overworld().getBlockAt(7, 70, 7);
        chest.setType(Material.CHEST);
        assertThat(world.blockEntities).contains("7,70,7");
        chest.setType(Material.STONE);
        assertThat(world.blockEntities).doesNotContain("7,70,7");
        chest.setType(Material.AIR);
    }

    @Test
    void breakNaturallyForwardsEveryOverloadToTheBridge() {
        FakeWorlds.FakeWorld world = bridge.worlds.world("minecraft:overworld");
        world.breaks.clear();
        Block block = overworld().getBlockAt(9, 70, 9);
        block.setType(Material.OAK_LOG);

        assertThat(block.breakNaturally()).isTrue();
        // Already air: nothing to break.
        assertThat(block.breakNaturally()).isFalse();
        block.setType(Material.OAK_LOG);
        assertThat(block.breakNaturally(new org.bukkit.inventory.ItemStack(Material.DIAMOND_SWORD)))
                .isTrue();
        block.setType(Material.OAK_LOG);
        assertThat(block.breakNaturally(false)).isTrue();
        block.setType(Material.OAK_LOG);
        assertThat(block.breakNaturally(false, false)).isTrue();
        block.setType(Material.OAK_LOG);
        assertThat(block.breakNaturally(new org.bukkit.inventory.ItemStack(Material.STICK), false))
                .isTrue();

        assertThat(world.breaks)
                .containsExactly(
                        "9,70,9,none,true,true",
                        "9,70,9,none,true,true",
                        "9,70,9,minecraft:diamond_sword,true,true",
                        "9,70,9,none,false,false", // the API default passes the flag for both
                        "9,70,9,none,false,false",
                        "9,70,9,minecraft:stick,false,false");
    }

    @Test
    void chunkTileEntitiesAreTheBlockEntityStatesOfThatChunk() {
        Block inside = overworld().getBlockAt(21, 70, 5);
        Block elsewhere = overworld().getBlockAt(100, 70, 100);
        inside.setType(Material.CHEST);
        elsewhere.setType(Material.CHEST);
        org.bukkit.Chunk chunk = overworld().getChunkAt(21 >> 4, 5 >> 4);

        org.bukkit.block.BlockState[] states = chunk.getTileEntities();

        assertThat(states).hasSize(1);
        assertThat(states[0]).isInstanceOf(org.bukkit.block.Chest.class);
        assertThat(states[0].getBlock()).isEqualTo(inside);
        assertThat(chunk.getTileEntities(false)).hasSize(1);
        assertThat(chunk.getTileEntities(block -> block.getY() > 100, true)).isEmpty();
        assertThat(chunk.getTileEntities(block -> true, true)).hasSize(1);
        inside.setType(Material.AIR);
        elsewhere.setType(Material.AIR);
        assertThat(chunk.getTileEntities()).isEmpty();
    }

    @Test
    void blockDataByKeyAndString() {
        BlockData log = Bukkit.createBlockData("minecraft:oak_log[axis=x]");
        assertThat(log.getMaterial()).isEqualTo(Material.OAK_LOG);
        assertThat(log.getAsString()).isEqualTo("minecraft:oak_log[axis=x]");
        assertThat(log.getAsString(true)).isEqualTo("minecraft:oak_log[axis=x]");
        BlockData plain = Material.OAK_LOG.createBlockData();
        assertThat(plain.getAsString()).isEqualTo("minecraft:oak_log[axis=y]");
        assertThat(log.matches(plain)).isTrue();
        assertThat(plain.matches(log)).isFalse();
        assertThat(Bukkit.createBlockData("oak_log").matches(plain)).isTrue();
        assertThat(plain.merge(log).getAsString()).isEqualTo("minecraft:oak_log[axis=x]");
        assertThat(Bukkit.createBlockData("minecraft:oak_log[axis=x]").merge(plain)).isNotNull();
        assertThat(log.clone()).isEqualTo(log);
        assertThatThrownBy(() -> Bukkit.createBlockData("minecraft:oak_log[axis=q]"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Bukkit.createBlockData("minecraft:nothing"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Material.DIAMOND.createBlockData())
                .isInstanceOf(NullPointerException.class);
        assertThat(plain.getAsString(true)).isEqualTo("minecraft:oak_log");
    }

    @Test
    void materialFactsForBlocks() {
        assertThat(Material.STONE.isBlock()).isTrue();
        assertThat(Material.STONE.isSolid()).isTrue();
        assertThat(Material.STONE.isOccluding()).isTrue();
        assertThat(Material.AIR.isAir()).isTrue();
        assertThat(Material.AIR.isSolid()).isFalse();
        assertThat(Material.WATER.isSolid()).isFalse();
        assertThat(Material.OAK_SLAB.isSolid()).isTrue();
        assertThat(Material.OAK_SLAB.isOccluding()).isFalse();
        assertThat(Material.DIAMOND.isBlock()).isFalse();
        assertThat(Material.DIAMOND.isSolid()).isFalse();
    }

    // --- world ---------------------------------------------------------------------------------

    @Test
    void worldBlockFunctions() {
        World world = overworld();
        assertThat(world.getSeaLevel()).isEqualTo(63);
        assertThat(world.getLogicalHeight()).isEqualTo(384);
        assertThat(world.getHighestBlockYAt(0, 0)).isEqualTo(62);
        assertThat(world.getHighestBlockAt(0, 0).getType()).isEqualTo(Material.STONE);
        world.getBlockAt(9, 90, 9).setType(Material.DIRT);
        assertThat(world.getHighestBlockYAt(new Location(world, 9, 0, 9))).isEqualTo(90);
        world.getBlockAt(9, 90, 9).setType(Material.AIR);
        assertThat(world.isChunkGenerated(100, 100)).isFalse();
    }

    @Test
    void worldBorderReadAndWrite() {
        var border = overworld().getWorldBorder();
        border.setSize(100);
        border.setCenter(10, -10);
        border.setDamageBuffer(2);
        assertThat(border.getSize()).isEqualTo(100);
        assertThat(border.getCenter()).isEqualTo(new Location(overworld(), 10, 0, -10));
        assertThat(border.getDamageBuffer()).isEqualTo(2);
        assertThat(border.isInside(new Location(overworld(), 50, 64, -10))).isTrue();
        assertThat(border.isInside(new Location(overworld(), 70, 64, -10))).isFalse();
        border.setSize(0.1);
        assertThat(border.getSize()).isEqualTo(1.0);
        assertThatThrownBy(() -> border.setCenter(1e9, 0))
                .isInstanceOf(IllegalArgumentException.class);
        border.reset();
        assertThat(border.getSize()).isEqualTo(5.9999968E7);
    }

    @Test
    void spawnLightningAndExplosions() {
        World world = overworld();
        var zombie =
                world.spawnEntity(
                        new Location(world, 1, 70, 1), org.bukkit.entity.EntityType.ZOMBIE);
        assertThat(zombie).isInstanceOf(org.bukkit.entity.LivingEntity.class);
        assertThat(zombie.getType()).isEqualTo(org.bukkit.entity.EntityType.ZOMBIE);
        assertThat(world.strikeLightning(new Location(world, 2, 70, 2))).isNotNull();
        assertThat(world.strikeLightningEffect(new Location(world, 2, 70, 2)).isEffect()).isTrue();
        assertThat(world.createExplosion(new Location(world, 3, 70, 3), 4f)).isTrue();
        assertThat(bridge.worlds.world("minecraft:overworld").explosions)
                .contains("4.0,false,true,false");
        world.setWeatherDuration(100);
        world.setThunderDuration(200);
        assertThat(world.getWeatherDuration()).isEqualTo(100);
        assertThat(world.getThunderDuration()).isEqualTo(200);
    }

    // --- block events --------------------------------------------------------------------------

    @Test
    void blockBreakEventCancelsExpAndDrops() {
        FakeBridge.FakePlayer fake = fake("Breaker");
        player("Breaker");
        seen.clear();
        BlockBreak hook =
                new BlockBreak(fake, "minecraft:overworld", 4, 62, 4, "minecraft:stone", 3);
        bridge.blocks.breakHook.fire(hook);
        assertThat(seen).hasSize(1);
        assertThat(((BlockBreakEvent) seen.get(0)).getBlock().getY()).isEqualTo(62);
        assertThat(hook.cancelled()).isFalse();
        assertThat(hook.exp()).isEqualTo(3);

        expToSet = 9;
        dropsOff = true;
        hook = new BlockBreak(fake, "minecraft:overworld", 4, 62, 4, "minecraft:stone", 3);
        bridge.blocks.breakHook.fire(hook);
        assertThat(hook.exp()).isEqualTo(9);
        assertThat(hook.dropItems()).isFalse();
        expToSet = -1;
        dropsOff = false;

        cancelBreaks = true;
        hook = new BlockBreak(fake, "minecraft:overworld", 4, 62, 4, "minecraft:stone", 3);
        bridge.blocks.breakHook.fire(hook);
        assertThat(hook.cancelled()).isTrue();
        cancelBreaks = false;
    }

    private dev.brms.eris.bridge.BlockDropItems drops(
            FakeBridge.FakePlayer fake, boolean vetoed, ItemSnapshot... items) {
        return new dev.brms.eris.bridge.BlockDropItems(
                fake,
                "minecraft:overworld",
                4,
                62,
                4,
                "minecraft:stone",
                java.util.List.of(items),
                vetoed);
    }

    @Test
    void blockDropItemEventListsIndexBoundItemsAndReportsEdits() {
        FakeBridge.FakePlayer fake = fake("Dropper");
        player("Dropper");
        ItemSnapshot stone = ItemSnapshot.of("minecraft:stone", 3);
        ItemSnapshot dirt = ItemSnapshot.of("minecraft:diamond", 2);
        ItemSnapshot sand = ItemSnapshot.of("minecraft:stick", 1);

        // Nothing touched: the payload stays clean (no edit state allocated, nothing reported).
        seen.clear();
        var clean = drops(fake, false, stone, dirt, sand);
        bridge.blocks.dropItemsHook.fire(clean);
        var event = (org.bukkit.event.block.BlockDropItemEvent) seen.get(0);
        assertThat(event.getItems()).hasSize(3);
        assertThat(event.getItems().get(0).getItemStack().getType()).isEqualTo(Material.STONE);
        assertThat(event.getItems().get(1).getItemStack().getAmount()).isEqualTo(2);
        assertThat(event.getBlockState().getType()).isEqualTo(Material.STONE);
        assertThat(event.getPlayer().getName()).isEqualTo("Dropper");
        assertThat(clean.edited()).isFalse();

        // Remove by list, remove by Item#remove, replace by setItemStack and in place.
        dropEdit =
                e -> {
                    e.getItems().remove(0);
                    e.getItems().get(1).remove();
                };
        var removed = drops(fake, false, stone, dirt, sand);
        bridge.blocks.dropItemsHook.fire(removed);
        assertThat(removed.isRemoved(0)).isTrue();
        assertThat(removed.isRemoved(1)).isFalse();
        assertThat(removed.isRemoved(2)).as("the plugin removed it through Item#remove").isTrue();

        dropEdit =
                e -> {
                    e.getItems()
                            .get(0)
                            .setItemStack(new org.bukkit.inventory.ItemStack(Material.DIAMOND, 5));
                    e.getItems().get(1).getItemStack().setAmount(7);
                };
        var replaced = drops(fake, false, stone, dirt, sand);
        bridge.blocks.dropItemsHook.fire(replaced);
        assertThat(replaced.replacement(0).typeKey()).isEqualTo("minecraft:diamond");
        assertThat(replaced.replacement(0).count()).isEqualTo(5);
        assertThat(replaced.replacement(1).count()).as("in-place edit").isEqualTo(7);
        assertThat(replaced.replacement(2)).as("untouched").isNull();
        assertThat(replaced.removedMask()).isZero();

        dropEdit = e -> e.setCancelled(true);
        var cancelled = drops(fake, false, stone);
        bridge.blocks.dropItemsHook.fire(cancelled);
        assertThat(cancelled.cancelled()).isTrue();

        // A mod-vetoed payload reaches listeners as cancelled and nothing they write counts.
        seen.clear();
        dropEdit = e -> e.getItems().clear();
        var vetoed = drops(fake, true, stone);
        bridge.blocks.dropItemsHook.fire(vetoed);
        assertThat(((org.bukkit.event.block.BlockDropItemEvent) seen.get(0)).isCancelled())
                .isTrue();
        assertThat(vetoed.isRemoved(0)).isFalse();
        dropEdit = e -> {};
    }

    private java.util.function.Consumer<BlockPlaceEvent> placeEdit = e -> {};

    private BlockPlace placement(FakeBridge.FakePlayer player, ItemSnapshot item) {
        return new BlockPlace(
                player,
                "minecraft:overworld",
                4,
                63,
                4,
                "minecraft:stone",
                "minecraft:air",
                4,
                62,
                4,
                item,
                false);
    }

    @Test
    void theStackOfAPlacementIsTheStackInTheHandAndARetypeRefusesIt() {
        FakeBridge.FakePlayer fake = fake("Builder");
        player("Builder");
        ItemSnapshot item = ItemSnapshot.of("minecraft:stone", 5);
        fake.inventory().set(fake.heldSlot(), item);
        cancelPlaces = false;

        placeEdit = e -> e.getItemInHand().setAmount(2);
        BlockPlace hook = placement(fake, item);
        bridge.blocks.placeHook.fire(hook);
        assertThat(fake.inventory().get(fake.heldSlot()).count()).isEqualTo(2);
        assertThat(hook.cancelled()).isFalse();

        fake.inventory().set(fake.heldSlot(), item);
        placeEdit = e -> e.getItemInHand().setType(Material.DIRT);
        hook = placement(fake, item);
        bridge.blocks.placeHook.fire(hook);
        assertThat(fake.inventory().get(fake.heldSlot()).typeKey()).isEqualTo("minecraft:dirt");
        assertThat(hook.cancelled()).as("the game would consume the old object").isTrue();

        // A mod that places from a stack of its own: the hand is left alone.
        fake.inventory().set(fake.heldSlot(), ItemSnapshot.of("minecraft:stick", 1));
        placeEdit = e -> e.getItemInHand().setAmount(1);
        bridge.blocks.placeHook.fire(placement(fake, item));
        assertThat(fake.inventory().get(fake.heldSlot()).typeKey()).isEqualTo("minecraft:stick");
        placeEdit = e -> {};
    }

    @Test
    void blockPlaceEventCarriesStateAndCancels() {
        FakeBridge.FakePlayer fake = fake("Placer");
        player("Placer");
        seen.clear();
        ItemSnapshot item = ItemSnapshot.of("minecraft:stone", 64);
        BlockPlace hook =
                new BlockPlace(
                        fake,
                        "minecraft:overworld",
                        4,
                        63,
                        4,
                        "minecraft:stone",
                        "minecraft:air",
                        4,
                        62,
                        4,
                        item,
                        false);
        bridge.blocks.placeHook.fire(hook);
        BlockPlaceEvent event = (BlockPlaceEvent) seen.get(0);
        assertThat(event.getBlockAgainst().getY()).isEqualTo(62);
        assertThat(event.getBlockReplacedState().getType()).isEqualTo(Material.AIR);
        assertThat(event.getItemInHand().getAmount()).isEqualTo(64);
        assertThat(event.getHand()).isEqualTo(org.bukkit.inventory.EquipmentSlot.HAND);
        assertThat(hook.cancelled()).isFalse();

        cancelPlaces = true;
        hook =
                new BlockPlace(
                        fake,
                        "minecraft:overworld",
                        4,
                        63,
                        4,
                        "minecraft:stone",
                        "minecraft:air",
                        4,
                        62,
                        4,
                        item,
                        true);
        bridge.blocks.placeHook.fire(hook);
        assertThat(hook.cancelled()).isTrue();
        cancelPlaces = false;
    }

    @Test
    void aPlacementOfSeveralBlocksIsOneMultiPlaceEventAndOneCancel() {
        FakeBridge.FakePlayer fake = fake("Areator");
        player("Areator");
        seen.clear();
        cancelPlaces = true;
        BlockPlace hook = multiPlacement(fake, false);
        bridge.blocks.placeHook.fire(hook);
        assertThat(seen).hasSize(1);
        var event = (org.bukkit.event.block.BlockMultiPlaceEvent) seen.get(0);
        assertThat(event.getReplacedBlockStates())
                .extracting(s -> s.getX() + " " + s.getType())
                .containsExactly("4 DIRT", "5 SHORT_GRASS");
        assertThat(event.getBlock().getX()).isEqualTo(4);
        assertThat(event.getBlockReplacedState().getType()).isEqualTo(Material.DIRT);
        assertThat(event.getBlockAgainst().getY()).isEqualTo(62);
        assertThat(hook.cancelled()).isTrue();

        seen.clear();
        cancelPlaces = false;
        BlockPlace vetoed = multiPlacement(fake, true);
        bridge.blocks.placeHook.fire(vetoed);
        assertThat(vetoed.cancelled()).as("a mod's veto stands").isTrue();
    }

    private BlockPlace multiPlacement(FakeBridge.FakePlayer player, boolean vetoed) {
        return new BlockPlace(
                player,
                "minecraft:overworld",
                java.util.List.of(
                        new BlockPlace.ReplacedBlock(
                                new dev.brms.eris.bridge.BlockCoord(4, 63, 4), "minecraft:dirt"),
                        new BlockPlace.ReplacedBlock(
                                new dev.brms.eris.bridge.BlockCoord(5, 63, 4),
                                "minecraft:short_grass")),
                "minecraft:farmland",
                4,
                62,
                4,
                ItemSnapshot.of("minecraft:stone", 1),
                false,
                vetoed);
    }

    // --- Player basics -------------------------------------------------------------------------

    @Test
    void presentationCallsReachTheBridge() {
        FakeBridge.FakePlayer fake = fake("Presenter");
        Player player = player("Presenter");
        player.sendTitle("Hello", "World", 5, 40, 10);
        player.resetTitle();
        player.hideTitle();
        assertThat(fake.titles).containsExactly("Hello|World|5,40,10", "reset", "hide");
        player.playSound(player.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 1f, 2f);
        player.playSound(
                player.getLocation(), "custom.sound", org.bukkit.SoundCategory.MUSIC, 0.5f, 1f);
        player.stopSound("custom.sound");
        assertThat(fake.sounds)
                .containsExactly(
                        "minecraft:entity.player.levelup|MASTER|1.0|2.0",
                        "custom.sound|MUSIC|0.5|1.0",
                        "stop custom.sound|null");
        player.setPlayerListHeader("head");
        player.setPlayerListFooter("foot");
        assertThat(fake.tabHeader).isEqualTo("\"head\"");
        assertThat(fake.tabFooter).isEqualTo("\"foot\"");
        player.setPlayerListName("Nick");
        assertThat(player.getPlayerListName()).isEqualTo("Nick");
        player.setPlayerListName(null);
        assertThat(player.getPlayerListName()).isEqualTo("Presenter");
    }

    @Test
    void bodyStateCallsReachTheBridge() {
        FakeBridge.FakePlayer fake = fake("Body");
        Player player = player("Body");
        player.setWalkSpeed(0.4f);
        player.setFlySpeed(0.3f);
        assertThat(player.getWalkSpeed()).isEqualTo(0.4f);
        assertThat(player.getFlySpeed()).isEqualTo(0.3f);
        assertThatThrownBy(() -> player.setWalkSpeed(2f))
                .isInstanceOf(IllegalArgumentException.class);
        player.setExp(0.5f);
        player.setLevel(12);
        player.setTotalExperience(300);
        assertThat(player.getExp()).isEqualTo(0.5f);
        assertThat(player.getLevel()).isEqualTo(12);
        assertThat(player.getTotalExperience()).isEqualTo(300);
        assertThatThrownBy(() -> player.setExp(2f)).isInstanceOf(IllegalArgumentException.class);
        player.setFireTicks(80);
        player.setFreezeTicks(20);
        player.setFallDistance(3f);
        assertThat(player.getFireTicks()).isEqualTo(80);
        assertThat(player.getFreezeTicks()).isEqualTo(20);
        assertThat(player.getMaxFreezeTicks()).isEqualTo(140);
        assertThat(player.getFallDistance()).isEqualTo(3f);
        assertThatThrownBy(() -> player.setFreezeTicks(-1))
                .isInstanceOf(IllegalArgumentException.class);
        fake.sneaking = true;
        assertThat(player.isSneaking()).isTrue();
        assertThat(player.getEyeLocation().getY()).isEqualTo(player.getLocation().getY() + 1.62);
        assertThat(player.getAddress().getPort()).isEqualTo(25565);
        assertThat(player.getLocale()).isEqualTo("en_us");
        player.setRemainingAir(100);
        assertThat(player.getRemainingAir()).isEqualTo(100);
        player.damage(4);
        player.damage(2, player);
        assertThat(fake.damage).containsExactly("4.0|none", "2.0|minecraft:player");
    }

    /** ADR-071: the event follows a change of visibility, and only a change. */
    @Test
    void hideAndShowEventsFollowAChangeOnly() {
        fake("Viewer");
        Player player = player("Viewer");
        fake("Other");
        Player other = player("Other");
        java.util.List<String> seen = new java.util.ArrayList<>();
        var plugin = Bukkit.getPluginManager().getPlugins()[0];
        org.bukkit.plugin.EventExecutor record =
                (listener, event) -> {
                    var entity =
                            event instanceof org.bukkit.event.player.PlayerHideEntityEvent hide
                                    ? hide.getEntity()
                                    : ((org.bukkit.event.player.PlayerShowEntityEvent) event)
                                            .getEntity();
                    seen.add(
                            event.getEventName()
                                    + " "
                                    + entity.getName()
                                    + " "
                                    + player.canSee(other));
                    // A handler that undoes the hide: each change is reported, none twice.
                    if (event instanceof org.bukkit.event.player.PlayerHideEntityEvent
                            && seen.size() > 2) {
                        player.showPlayer(other);
                    }
                };
        var listener = new org.bukkit.event.Listener() {};
        for (var type :
                java.util.List.of(
                        org.bukkit.event.player.PlayerHideEntityEvent.class,
                        org.bukkit.event.player.PlayerShowEntityEvent.class)) {
            Bukkit.getPluginManager()
                    .registerEvent(
                            type, listener, org.bukkit.event.EventPriority.NORMAL, record, plugin);
        }
        player.showPlayer(other);
        player.hidePlayer(player);
        assertThat(seen).isEmpty();
        player.hidePlayer(other);
        player.hidePlayer(other);
        player.showPlayer(other);
        player.showPlayer(other);
        assertThat(seen)
                .containsExactly(
                        "PlayerHideEntityEvent Other false", "PlayerShowEntityEvent Other true");
        player.hidePlayer(other);
        assertThat(seen)
                .endsWith("PlayerHideEntityEvent Other false", "PlayerShowEntityEvent Other true");
        assertThat(player.canSee(other)).isTrue();
        org.bukkit.event.HandlerList.unregisterAll(listener);
    }

    @Test
    void hidePlayerChatCommandsAndStatistics() {
        FakeBridge.FakePlayer viewer = fake("Viewer");
        Player player = player("Viewer");
        Player other = player("Other");
        assertThat(player.canSee(other)).isTrue();
        player.hidePlayer(other);
        assertThat(player.canSee(other)).isFalse();
        player.showPlayer(other);
        assertThat(player.canSee(other)).isTrue();
        player.chat("hello");
        player.updateCommands();
        assertThat(viewer.chats).containsExactly("hello");
        assertThat(viewer.commandUpdates).isEqualTo(1);
        viewer.stats.put("minecraft:custom/minecraft:play_time", 1200);
        assertThat(player.getStatistic(org.bukkit.Statistic.PLAY_ONE_MINUTE)).isEqualTo(1200);
        player.setStatistic(org.bukkit.Statistic.LEAVE_GAME, 3);
        assertThat(player.getStatistic(org.bukkit.Statistic.LEAVE_GAME)).isEqualTo(3);
        player.setGameMode(GameMode.CREATIVE);
        assertThat(player.getGameMode()).isEqualTo(GameMode.CREATIVE);
    }

    /** The names Paper's {@code CraftStatistic} gives the game where Bukkit's differ. */
    private static final java.util.Map<String, String> PAPER_STATISTIC_NAMES =
            java.util.Map.ofEntries(
                    java.util.Map.entry("DROP_COUNT", "drop"),
                    java.util.Map.entry("PLAY_ONE_MINUTE", "play_time"),
                    java.util.Map.entry("CAKE_SLICES_EATEN", "eat_cake_slice"),
                    java.util.Map.entry("CAULDRON_FILLED", "fill_cauldron"),
                    java.util.Map.entry("CAULDRON_USED", "use_cauldron"),
                    java.util.Map.entry("ARMOR_CLEANED", "clean_armor"),
                    java.util.Map.entry("BANNER_CLEANED", "clean_banner"),
                    java.util.Map.entry("BREWINGSTAND_INTERACTION", "interact_with_brewingstand"),
                    java.util.Map.entry("BEACON_INTERACTION", "interact_with_beacon"),
                    java.util.Map.entry("DROPPER_INSPECTED", "inspect_dropper"),
                    java.util.Map.entry("HOPPER_INSPECTED", "inspect_hopper"),
                    java.util.Map.entry("DISPENSER_INSPECTED", "inspect_dispenser"),
                    java.util.Map.entry("NOTEBLOCK_PLAYED", "play_noteblock"),
                    java.util.Map.entry("NOTEBLOCK_TUNED", "tune_noteblock"),
                    java.util.Map.entry("FLOWER_POTTED", "pot_flower"),
                    java.util.Map.entry("TRAPPED_CHEST_TRIGGERED", "trigger_trapped_chest"),
                    java.util.Map.entry("ENDERCHEST_OPENED", "open_enderchest"),
                    java.util.Map.entry("ITEM_ENCHANTED", "enchant_item"),
                    java.util.Map.entry("RECORD_PLAYED", "play_record"),
                    java.util.Map.entry("FURNACE_INTERACTION", "interact_with_furnace"),
                    java.util.Map.entry(
                            "CRAFTING_TABLE_INTERACTION", "interact_with_crafting_table"),
                    java.util.Map.entry("CHEST_OPENED", "open_chest"),
                    java.util.Map.entry("SHULKER_BOX_OPENED", "open_shulker_box"));

    @Test
    void everyUntypedStatisticReadsAndWritesTheGamesName() {
        FakeBridge.FakePlayer fake = fake("Statistician");
        Player player = player("Statistician");
        for (org.bukkit.Statistic statistic : org.bukkit.Statistic.values()) {
            if (statistic.getType() != org.bukkit.Statistic.Type.UNTYPED) {
                continue;
            }
            String name =
                    PAPER_STATISTIC_NAMES.getOrDefault(
                            statistic.name(), statistic.name().toLowerCase(java.util.Locale.ROOT));
            fake.stats.clear();
            player.setStatistic(statistic, 7);
            assertThat(fake.stats)
                    .as(statistic.name())
                    .containsOnlyKeys("minecraft:custom/minecraft:" + name);
            assertThat(player.getStatistic(statistic)).as(statistic.name()).isEqualTo(7);
            assertThat(Bukkit.getUnsafe().getStatisticCriteriaKey(statistic))
                    .isEqualTo("minecraft.custom:minecraft." + name);
        }
    }

    @Test
    void clientTimeWeatherAndWorkstations() {
        FakeBridge.FakePlayer fake = fake("Client");
        Player player = player("Client");
        player.setPlayerTime(6000, false);
        assertThat(fake.clientTime)
                .isEqualTo(overworld().getFullTime() - overworld().getFullTime() % 24000 + 6000);
        assertThat(fake.clientTimeFixed).isTrue();
        assertThat(player.isPlayerTimeRelative()).isFalse();
        assertThat(player.getPlayerTimeOffset()).isEqualTo(6000);
        player.resetPlayerTime();
        assertThat(fake.clientTime).isNull();
        assertThat(player.isPlayerTimeRelative()).isTrue();
        player.setPlayerWeather(org.bukkit.WeatherType.DOWNFALL);
        assertThat(fake.clientWeather).isTrue();
        assertThat(player.getPlayerWeather()).isEqualTo(org.bukkit.WeatherType.DOWNFALL);
        player.resetPlayerWeather();
        assertThat(fake.clientWeather).isNull();
        player.setCompassTarget(new Location(overworld(), 8, 64, 8));
        assertThat(player.getCompassTarget().getBlockX()).isEqualTo(8);
        assertThat(player.openWorkbench(new Location(overworld(), 0, 70, 0), false)).isNull();
        player.openWorkbench(null, true);
        player.openAnvil(null, true);
        assertThat(fake.workstations)
                .containsExactly("minecraft:crafting|Crafting", "minecraft:anvil|Repair");
    }

    @Test
    void effectsAndEquipment() {
        Player player = player("Gear");
        assertThat(PotionEffectType.SPEED).isNotNull();
        assertThat(PotionEffectType.SPEED.getKey().asString()).isEqualTo("minecraft:speed");
        assertThat(player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 200, 1)))
                .isTrue();
        assertThat(player.hasPotionEffect(PotionEffectType.SPEED)).isTrue();
        PotionEffect effect = player.getPotionEffect(PotionEffectType.SPEED);
        assertThat(effect.getDuration()).isEqualTo(200);
        assertThat(effect.getAmplifier()).isEqualTo(1);
        assertThat(player.getActivePotionEffects()).hasSize(1);
        player.removePotionEffect(PotionEffectType.SPEED);
        assertThat(player.getActivePotionEffects()).isEmpty();

        var equipment = player.getEquipment();
        equipment.setHelmet(new org.bukkit.inventory.ItemStack(Material.DIAMOND));
        assertThat(equipment.getHelmet().getType()).isEqualTo(Material.DIAMOND);
        assertThat(equipment.getChestplate()).isNull();
        assertThat(equipment.getBootsDropChance()).isEqualTo(1f);
        assertThatThrownBy(() -> equipment.setBootsDropChance(0f))
                .isInstanceOf(UnsupportedOperationException.class);
        equipment.clear();
        assertThat(equipment.getHelmet()).isNull();
    }

    @Test
    void timingsApiIsHarmless() {
        co.aikar.timings.Timing timing = co.aikar.timings.Timings.of(plugin, "probe");
        timing.startTiming();
        timing.stopTiming();
        try (co.aikar.timings.Timing scoped =
                co.aikar.timings.Timings.of(plugin, "scoped").startTiming()) {
            assertThat(scoped).isNotNull();
        }
        assertThat(co.aikar.timings.Timings.isTimingsEnabled()).isFalse();
    }
}
