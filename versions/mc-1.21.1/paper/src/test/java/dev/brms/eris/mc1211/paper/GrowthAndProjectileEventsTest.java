// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.entity.ProjectileCollideEvent;
import dev.brms.eris.bridge.BlockChanges;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFertilize;
import dev.brms.eris.bridge.BlockGrow;
import dev.brms.eris.bridge.CloudPotion;
import dev.brms.eris.bridge.EntityShootBow;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LingeringSplash;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PortalTravel;
import dev.brms.eris.bridge.PotionSplash;
import dev.brms.eris.bridge.ProjectileHit;
import dev.brms.eris.bridge.ProjectileImpact;
import dev.brms.eris.bridge.StructureGrow;
import dev.brms.eris.bridge.TeleportReason;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.PortalType;
import org.bukkit.TreeType;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Pig;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.LingeringPotionSplashEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The bindings of ADR-064 and ADR-065: what each event shows, and what is written back. */
@SuppressWarnings("deprecation") // ProjectileCollideEvent, which Paper still fires
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GrowthAndProjectileEventsTest {

    private static final BlockCoord ROOT = new BlockCoord(0, 63, 0);
    private static final LocationRecord HERE =
            new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0);
    private static final LocationRecord THERE =
            new LocationRecord("minecraft:the_nether", 2, 70, 3, 0, 0);

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private int generation;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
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
    }

    /** One binding per JVM, and listeners stay registered: older tests' handlers go quiet. */
    @AfterEach
    void forgetListeners() {
        generation++;
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <E extends Event> void listen(Class<E> type, Consumer<E> handler) {
        int registeredIn = generation;
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (registeredIn == generation && type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    private static BlockChanges tree() {
        return new BlockChanges(
                List.of(ROOT, new BlockCoord(0, 64, 0), new BlockCoord(1, 64, 0)),
                i -> "minecraft:oak_log[axis=y]");
    }

    private StructureGrow structure(BlockChanges changes, String feature) {
        return new StructureGrow(
                "minecraft:overworld", ROOT, Optional.of(feature), true, Optional.empty(), changes);
    }

    @Test
    void removedAndChangedStatesOfATreeAreWrittenBack() {
        List<TreeType> species = new ArrayList<>();
        listen(
                StructureGrowEvent.class,
                event -> {
                    species.add(event.getSpecies());
                    var blocks = event.getBlocks();
                    blocks.get(1).setType(Material.STONE);
                    blocks.remove(2);
                });
        BlockChanges changes = tree();
        StructureGrow hook = structure(changes, "minecraft:fancy_oak_bees_005");
        bridge.blocks.structureHook.fire(hook);

        assertThat(hook.cancelled()).isFalse();
        assertThat(species).containsExactly(TreeType.BIG_TREE);
        assertThat(changes.isRemoved(0)).isFalse();
        assertThat(changes.replacement(0)).isNull();
        assertThat(changes.replacement(1)).isEqualTo("minecraft:stone");
        assertThat(changes.isRemoved(2)).isTrue();

        bridge.blocks.structureHook.fire(structure(tree(), "somemod:glow_tree"));
        assertThat(species).last().isEqualTo(TreeType.TREE);
    }

    @Test
    void fertilizeStartsAsTheTreeWasLeftAndMayTakeARefusalBack() {
        List<Object> seen = new ArrayList<>();
        listen(
                BlockFertilizeEvent.class,
                event -> {
                    seen.add(event.isCancelled());
                    seen.add(event.getBlocks().size());
                    event.setCancelled(false);
                });
        BlockChanges changes = tree();
        changes.remove(2);
        BlockFertilize hook =
                new BlockFertilize("minecraft:overworld", ROOT, Optional.empty(), changes, true);
        bridge.blocks.fertilizeHook.fire(hook);

        assertThat(seen).containsExactly(true, 2);
        assertThat(hook.cancelled()).isFalse();
    }

    @Test
    void aGrowStateIsWrittenBackOnlyWhenChanged() {
        List<Boolean> edit = new ArrayList<>(List.of(false));
        listen(
                BlockGrowEvent.class,
                event -> {
                    var state = event.getNewState();
                    if (edit.get(0)) {
                        state.setType(Material.STONE);
                    }
                });
        BlockGrow same = new BlockGrow("minecraft:overworld", ROOT, () -> "minecraft:wheat[age=1]");
        bridge.blocks.growHook.fire(same);
        assertThat(same.edited()).isFalse();

        edit.set(0, true);
        BlockGrow changed =
                new BlockGrow("minecraft:overworld", ROOT, () -> "minecraft:wheat[age=1]");
        bridge.blocks.growHook.fire(changed);
        assertThat(changed.newState()).isEqualTo("minecraft:stone");
    }

    @Test
    void aCollideCancelSeedsTheHitAndEitherEventWorksAlone() {
        var zombie = new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", HERE);
        var arrow = new FakeWorlds.FakeEntity(bridge, "minecraft:arrow", HERE);
        List<Boolean> seen = new ArrayList<>();
        listen(ProjectileCollideEvent.class, event -> event.setCancelled(true));
        ProjectileHit alone = new ProjectileHit(arrow, ProjectileImpact.onEntity(zombie));
        bridge.projectileHit.fire(alone);
        assertThat(alone.cancelled()).isTrue();

        listen(ProjectileHitEvent.class, event -> seen.add(event.isCancelled()));
        ProjectileHit both = new ProjectileHit(arrow, ProjectileImpact.onEntity(zombie));
        bridge.projectileHit.fire(both);
        assertThat(seen).containsExactly(true);
        assertThat(both.cancelled()).isTrue();
    }

    private EntityShootBow shot(FakeWorlds.FakeEntity arrow) {
        var bows = bridge.items.createContainer(9);
        bows.set(0, ItemSnapshot.of("minecraft:bow", 1));
        return new EntityShootBow(
                new FakeWorlds.FakeLiving(bridge, "minecraft:skeleton", HERE),
                bows.live(0),
                ItemSnapshot.of("minecraft:arrow", 1),
                arrow,
                false,
                0.8f);
    }

    @Test
    void aBowShotIsRefusedOrItsProjectileReplaced() {
        var other = new FakeWorlds.FakeEntity(bridge, "minecraft:snowball", HERE);
        List<String> mode = new ArrayList<>(List.of("refuse"));
        List<Boolean> valid = new ArrayList<>();
        listen(
                EntityShootBowEvent.class,
                event -> {
                    valid.add(event.getConsumable().getType() == Material.ARROW);
                    if (mode.get(0).equals("refuse")) {
                        event.setCancelled(true);
                    } else {
                        event.setProjectile(
                                ((ErisServer) Bukkit.getServer()).objects().entity(other));
                    }
                });
        var arrow = new FakeWorlds.FakeEntity(bridge, "minecraft:arrow", HERE);
        EntityShootBow refused = shot(arrow);
        bridge.shootBow.fire(refused);
        assertThat(refused.cancelled()).isTrue();
        assertThat(refused.projectileReplaced()).isFalse();

        mode.set(0, "replace");
        EntityShootBow replaced = shot(arrow);
        bridge.shootBow.fire(replaced);
        assertThat(replaced.cancelled()).isFalse();
        assertThat(replaced.projectileReplaced()).isTrue();
        assertThat(valid).containsExactly(true, true);
    }

    @Test
    void anUneditedSplashIsLeftToTheGameAndAnEditedOneIsWritten() {
        var zombie = new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", HERE);
        var potion = new FakeWorlds.FakeEntity(bridge, "minecraft:potion", HERE);
        List<Double> set = new ArrayList<>();
        listen(
                PotionSplashEvent.class,
                event -> {
                    event.getPotion().getEffects();
                    if (!set.isEmpty()) {
                        for (var living : event.getAffectedEntities()) {
                            event.setIntensity(living, set.get(0));
                        }
                    }
                });
        var impact = ProjectileImpact.onEntity(zombie);
        List<PotionSplash.Affected> affected = List.of(new PotionSplash.Affected(zombie, 1.0));
        PotionSplash unedited = new PotionSplash(potion, impact, affected);
        bridge.potionSplash.fire(unedited);
        assertThat(unedited.edited()).isFalse();

        set.add(0.25);
        PotionSplash edited = new PotionSplash(potion, impact, affected);
        bridge.potionSplash.fire(edited);
        assertThat(edited.edited()).isTrue();
        assertThat(edited.affected()).containsExactly(new PotionSplash.Affected(zombie, 0.25));
    }

    @Test
    void anArrowsPotionIsReadAndEditedAsPapers() {
        var fake = new FakeWorlds.FakeArrow(bridge, HERE);
        Arrow arrow = (Arrow) ((ErisServer) Bukkit.getServer()).objects().entity(fake);
        assertThat(arrow.getBasePotionType()).isNull();
        assertThat(arrow.getCustomEffects()).isEmpty();
        assertThat(arrow.getColor()).isNull();

        arrow.setBasePotionType(PotionType.POISON);
        PotionEffect slow = new PotionEffect(PotionEffectType.SLOWNESS, 200, 1);
        assertThat(arrow.addCustomEffect(slow, false)).isTrue();
        assertThat(arrow.addCustomEffect(slow, false)).isFalse();
        assertThat(arrow.addCustomEffect(slow, true)).isTrue();
        assertThat(arrow.getBasePotionType()).isEqualTo(PotionType.POISON);
        assertThat(arrow.hasCustomEffects()).isTrue();
        assertThat(arrow.hasCustomEffect(PotionEffectType.SLOWNESS)).isTrue();
        assertThat(arrow.getCustomEffects()).hasSize(1);

        arrow.setColor(Color.RED);
        assertThat(arrow.getColor()).isEqualTo(Color.RED);
        arrow.setBasePotionType(null);
        assertThat(arrow.getBasePotionType()).isNull();
        assertThat(arrow.getCustomEffects()).hasSize(1);

        assertThat(arrow.removeCustomEffect(PotionEffectType.SLOWNESS)).isTrue();
        assertThat(arrow.removeCustomEffect(PotionEffectType.SLOWNESS)).isFalse();
        arrow.clearCustomEffects();
        assertThat(arrow.hasCustomEffects()).isFalse();
    }

    @Test
    @SuppressWarnings("removal") // PotionEffectType#getName, which WorldGuard still calls
    void anEffectIsNamedAsPaperNamesIt() {
        assertThat(PotionEffectType.SLOWNESS.getName()).isEqualTo("SLOW");
        assertThat(PotionEffectType.DARKNESS.getName()).isEqualTo("DARKNESS");
        // What a plugin stored reads back, by the old name and the new one.
        assertThat(PotionEffectType.getByName("SLOW")).isSameAs(PotionEffectType.SLOWNESS);
        assertThat(PotionEffectType.getByName("slowness")).isSameAs(PotionEffectType.SLOWNESS);
        assertThat(PotionEffectType.TRIAL_OMEN.getName()).isEqualTo("minecraft:trial_omen");
    }

    @Test
    void aFallingBlocksDropAndAPigsSaddleAreReadAndWritten() {
        var objects = ((ErisServer) Bukkit.getServer()).objects();
        var fallingFake = new FakeWorlds.FakeFalling(bridge, HERE);
        FallingBlock falling = (FallingBlock) objects.entity(fallingFake);
        assertThat(falling.getDropItem()).isTrue();
        falling.setDropItem(false);
        assertThat(fallingFake.drops).isFalse();

        var pigFake = new FakeWorlds.FakeLiving(bridge, "minecraft:pig", HERE);
        Pig pig = (Pig) objects.entity(pigFake);
        assertThat(pig.hasSaddle()).isFalse();
        pig.setSaddle(true);
        assertThat(pig.hasSaddle()).isTrue();
    }

    @Test
    void aLingeringCloudIsEditedAndMayBeAllowedEmpty() {
        var potion = new FakeWorlds.FakeEntity(bridge, "minecraft:potion", HERE);
        var cloud = new FakeWorlds.FakeCloud(bridge, HERE);
        listen(
                LingeringPotionSplashEvent.class,
                event -> {
                    event.getAreaEffectCloud().setRadius(5);
                    event.getAreaEffectCloud()
                            .setBasePotionType(org.bukkit.potion.PotionType.LONG_SWIFTNESS);
                    event.allowsEmptyCreation(true);
                });
        LingeringSplash hook =
                new LingeringSplash(
                        potion,
                        ProjectileImpact.onEntity(
                                new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", HERE)),
                        cloud);
        bridge.lingeringSplash.fire(hook);

        assertThat(cloud.radius).isEqualTo(5);
        assertThat(cloud.potion)
                .isEqualTo(
                        new CloudPotion(
                                Optional.of("minecraft:long_swiftness"),
                                java.util.OptionalInt.empty(),
                                List.of()));
        assertThat(hook.allowEmptyCloud()).isTrue();
        assertThat(hook.cancelled()).isFalse();
    }

    @Test
    void portalsCarryTheirCausesAndWriteBackOnlyChanges() {
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        List<Object> seen = new ArrayList<>();
        List<Boolean> move = new ArrayList<>(List.of(false));
        listen(
                PlayerPortalEvent.class,
                event -> {
                    seen.add(event.getCause());
                    seen.add(event.getSearchRadius());
                    seen.add(event.getCreationRadius());
                    if (move.get(0)) {
                        event.getTo().add(10, 0, 0);
                        event.setSearchRadius(7);
                    }
                });
        listen(
                EntityPortalEvent.class,
                event -> {
                    seen.add(event.getPortalType());
                    event.setCancelled(true);
                });
        PortalTravel same =
                new PortalTravel(player, HERE, THERE, TeleportReason.NETHER_PORTAL, 128, 16);
        LocationRecord untouched = same.to();
        bridge.portalTravel.fire(same);
        assertThat(same.to()).isSameAs(untouched);

        move.set(0, true);
        PortalTravel moved =
                new PortalTravel(player, HERE, THERE, TeleportReason.NETHER_PORTAL, 128, 16);
        bridge.portalTravel.fire(moved);
        assertThat(moved.to().x()).isEqualTo(12);
        assertThat(moved.searchRadius()).isEqualTo(7);

        move.set(0, false);
        bridge.portalTravel.fire(PortalTravel.throughModPortal(player, HERE, THERE));
        var item = new FakeWorlds.FakeEntity(bridge, "minecraft:item", HERE);
        PortalTravel entity = PortalTravel.throughModPortal(item, HERE, THERE);
        bridge.portalTravel.fire(entity);
        assertThat(entity.cancelled()).isTrue();

        assertThat(seen)
                .containsExactly(
                        TeleportCause.NETHER_PORTAL,
                        128,
                        16,
                        TeleportCause.NETHER_PORTAL,
                        128,
                        16,
                        TeleportCause.UNKNOWN,
                        0,
                        0,
                        PortalType.CUSTOM);
    }

    /** Create asks a portal for an entity that is in no world. */
    @Test
    void aTravellerInNoWorldIsStillAnEntityInTheEvent() {
        var cart = new FakeWorlds.FakeEntity(bridge, "minecraft:minecart", HERE);
        bridge.worlds.world("minecraft:overworld").entities.remove(cart);
        assertThat(bridge.worlds.world("minecraft:overworld").entity(cart.uuid())).isEmpty();
        List<Object> seen = new ArrayList<>();
        listen(
                EntityPortalEvent.class,
                event -> {
                    seen.add(event.getEntity().getType());
                    seen.add(event.getEntity().getLocation().getBlockY());
                    seen.add(event.getFrom().getBlockY());
                });
        bridge.portalTravel.fire(PortalTravel.throughModPortal(cart, HERE, THERE));

        assertThat(seen).containsExactly(org.bukkit.entity.EntityType.MINECART, 65, 65);
    }
}
