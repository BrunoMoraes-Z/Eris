// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.EntityBlockChange;
import dev.brms.eris.bridge.EntityBlockForm;
import dev.brms.eris.bridge.EntityBlockUse;
import dev.brms.eris.bridge.LocationRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowman;
import org.bukkit.entity.Wither;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.EntityBreakDoorEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The events of ADR-045 over a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EntityWorldEventsTest {

    private static final String WORLD = "minecraft:overworld";
    private static final BlockCoord BELOW = new BlockCoord(3, 69, 4);
    private static final LocationRecord AT = new LocationRecord(WORLD, 3, 70, 4, 0, 0);

    private final FakeBridge bridge = new FakeBridge();
    private final Listener marker = new Listener() {};
    private PaperBinding binding;
    private Plugin plugin;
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
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
    }

    /** One binding per JVM, and listeners cannot be removed: older tests' handlers go quiet. */
    @AfterEach
    void forgetListeners() {
        generation++;
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <E extends Event> List<E> record(Class<E> type, java.util.function.Consumer<E> also) {
        List<E> seen = new ArrayList<>();
        int registeredIn = generation;
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (registeredIn == generation && type.isInstance(event)) {
                                seen.add(type.cast(event));
                                also.accept(type.cast(event));
                            }
                        },
                        plugin);
        return seen;
    }

    private FakeWorlds.FakeLiving mob(String type) {
        return new FakeWorlds.FakeLiving(bridge, type, AT);
    }

    private EntityBlockChange change(EntityBlockChange.Kind kind, String mob, AtomicInteger reads) {
        return new EntityBlockChange(
                kind,
                mob(mob),
                WORLD,
                BELOW,
                () -> {
                    reads.incrementAndGet();
                    return "minecraft:dirt";
                });
    }

    @Test
    void aChangeBuildsNoBlockDataUntilAListenerReadsIt() {
        List<EntityChangeBlockEvent> seen = record(EntityChangeBlockEvent.class, e -> {});
        AtomicInteger reads = new AtomicInteger();
        var hook = change(EntityBlockChange.Kind.CHANGE, "minecraft:enderman", reads);

        bridge.changeBlock.fire(hook);

        EntityChangeBlockEvent event = seen.get(0);
        assertThat(event.getEventName()).isEqualTo("EntityChangeBlockEvent");
        assertThat(reads).hasValue(0);
        assertThat(event.getTo()).isEqualTo(Material.DIRT);
        assertThat(event.getBlockData().getAsString()).isEqualTo("minecraft:dirt");
        assertThat(event.getTo()).isEqualTo(Material.DIRT);
        assertThat(reads).hasValue(1);
        assertThat(event.getBlock().getY()).isEqualTo(69);
        assertThat(event.getEntity()).isInstanceOf(Enderman.class).isInstanceOf(Monster.class);
        assertThat(event.getEntityType()).isEqualTo(EntityType.ENDERMAN);
        assertThat(hook.cancelled()).isFalse();
    }

    @Test
    void aDoorIsTheSubclassAndReachesTheListenersOfTheParent() {
        List<EntityChangeBlockEvent> seen =
                record(EntityChangeBlockEvent.class, e -> e.setCancelled(true));
        var hook =
                change(EntityBlockChange.Kind.BREAK_DOOR, "minecraft:zombie", new AtomicInteger());

        bridge.changeBlock.fire(hook);

        assertThat(seen.get(0)).isInstanceOf(EntityBreakDoorEvent.class);
        assertThat(seen.get(0).getEventName()).isEqualTo("EntityBreakDoorEvent");
        assertThat(seen.get(0).getTo()).isEqualTo(Material.DIRT);
        assertThat(seen.get(0).getBlockData().getAsString()).isEqualTo("minecraft:dirt");
        assertThat(((EntityBreakDoorEvent) seen.get(0)).getEntity().getType())
                .isEqualTo(EntityType.ZOMBIE);
        assertThat(hook.cancelled()).isTrue();
    }

    @Test
    void theMobsProtectionPluginsTestByTypeHaveTheirInterfaces() {
        var objects = ((ErisServer) Bukkit.getServer()).objects();
        assertThat(objects.entity(mob("minecraft:snow_golem"))).isInstanceOf(Snowman.class);
        assertThat(objects.entity(mob("minecraft:wither"))).isInstanceOf(Wither.class);
        assertThat(objects.entity(mob("minecraft:enderman"))).isInstanceOf(Enderman.class);
        assertThat(objects.entity(mob("minecraft:zombie")))
                .isNotInstanceOf(Enderman.class)
                .isNotInstanceOf(Wither.class);
    }

    @Test
    void aMobTouchingABlockIsAnEntityInteractEvent() {
        List<EntityInteractEvent> seen =
                record(EntityInteractEvent.class, e -> e.setCancelled(true));
        var hook = new EntityBlockUse(mob("minecraft:cow"), WORLD, BELOW);

        bridge.useBlock.fire(hook);

        assertThat(seen.get(0).getEntity().getType()).isEqualTo(EntityType.COW);
        assertThat(seen.get(0).getBlock().getY()).isEqualTo(69);
        assertThat(hook.cancelled()).isTrue();
    }

    @Test
    void aPlayerTouchingABlockIsAPhysicalInteractionWithPapersArguments() {
        var player = bridge.connect("Walker");
        List<EntityInteractEvent> mobs = record(EntityInteractEvent.class, e -> {});
        List<PlayerInteractEvent> seen =
                record(PlayerInteractEvent.class, e -> e.setCancelled(true));
        var hook = new EntityBlockUse(player, WORLD, BELOW);

        bridge.useBlock.fire(hook);

        PlayerInteractEvent event = seen.get(0);
        assertThat(event.getPlayer()).isInstanceOf(Player.class);
        assertThat(event.getAction()).isEqualTo(Action.PHYSICAL);
        assertThat(event.getItem()).isNull();
        assertThat(event.getHand()).isNull();
        assertThat(event.getBlockFace()).isEqualTo(BlockFace.SELF);
        assertThat(event.getClickedBlock().getY()).isEqualTo(69);
        assertThat(hook.cancelled()).isTrue();
        assertThat(mobs).isEmpty();
    }

    @Test
    void anEntityBlockFormCarriesItsEntityAndAnEditTravelsBack() {
        List<BlockFormEvent> parent = record(BlockFormEvent.class, e -> {});
        List<EntityBlockFormEvent> seen = record(EntityBlockFormEvent.class, e -> {});
        AtomicInteger reads = new AtomicInteger();
        var untouched =
                new EntityBlockForm(
                        mob("minecraft:snow_golem"),
                        WORLD,
                        BELOW,
                        () -> {
                            reads.incrementAndGet();
                            return "minecraft:stone";
                        });

        bridge.formBlock.fire(untouched);

        assertThat(parent).hasSize(1);
        assertThat(seen.get(0).getEntity()).isInstanceOf(Snowman.class);
        assertThat(seen.get(0).getEventName()).isEqualTo("EntityBlockFormEvent");
        assertThat(reads).hasValue(0);

        record(EntityBlockFormEvent.class, e -> e.getNewState().setType(Material.DIRT));
        var edited =
                new EntityBlockForm(mob("minecraft:wither"), WORLD, BELOW, () -> "minecraft:stone");
        bridge.formBlock.fire(edited);

        assertThat(edited.edited()).isTrue();
        assertThat(edited.newState()).isEqualTo("minecraft:dirt");
        assertThat(edited.cancelled()).isFalse();

        record(EntityBlockFormEvent.class, e -> e.setCancelled(true));
        var refused =
                new EntityBlockForm(mob("minecraft:wither"), WORLD, BELOW, () -> "minecraft:stone");
        bridge.formBlock.fire(refused);

        assertThat(refused.cancelled()).isTrue();
        assertThat(refused.edited()).isFalse();
    }
}
