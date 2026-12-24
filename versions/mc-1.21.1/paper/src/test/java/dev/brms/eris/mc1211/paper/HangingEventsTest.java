// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HangingBreak;
import dev.brms.eris.bridge.HangingPlace;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.ObjectDamage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.GlowItemFrame;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LeashHitch;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Painting;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The hanging and object-damage events of ADR-039 over a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HangingEventsTest {

    private static final String WORLD = "minecraft:overworld";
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

    private FakeWorlds.FakeEntity entity(String type) {
        return new FakeWorlds.FakeEntity(bridge, type, AT);
    }

    private Entity wrap(EntityBridge entity) {
        return ((ErisServer) Bukkit.getServer()).objects().entity(entity);
    }

    private ObjectDamage damage(
            EntityBridge victim, String type, EntityBridge direct, double amount) {
        ObjectDamage hook =
                new ObjectDamage(
                        victim,
                        type,
                        Optional.ofNullable(direct),
                        Optional.ofNullable(direct),
                        amount);
        bridge.objectDamage.fire(hook);
        return hook;
    }

    @Test
    void theWrappersAnswerTheTypeChecksOfTheProtectionPlugins() {
        Entity frame = wrap(entity("minecraft:item_frame"));
        assertThat(frame).isInstanceOf(ItemFrame.class).isInstanceOf(Hanging.class);
        assertThat(frame.getType()).isEqualTo(EntityType.ITEM_FRAME);
        Entity glow = wrap(entity("minecraft:glow_item_frame"));
        assertThat(glow).isInstanceOf(GlowItemFrame.class).isInstanceOf(ItemFrame.class);
        assertThat(glow.getType()).isEqualTo(EntityType.GLOW_ITEM_FRAME);
        assertThat(wrap(entity("minecraft:painting"))).isInstanceOf(Painting.class);
        assertThat(wrap(entity("minecraft:leash_knot"))).isInstanceOf(LeashHitch.class);
        assertThat(wrap(entity("minecraft:end_crystal")))
                .isInstanceOf(EnderCrystal.class)
                .isNotInstanceOf(Hanging.class);
        var stand = new FakeWorlds.FakeLiving(bridge, "minecraft:armor_stand", AT);
        assertThat(wrap(stand)).isInstanceOf(ArmorStand.class).isInstanceOf(LivingEntity.class);
        assertThat(wrap(stand).getType()).isEqualTo(EntityType.ARMOR_STAND);
        assertThat(wrap(stand)).isSameAs(wrap(stand));
    }

    private org.bukkit.entity.TNTPrimed tnt(EntityBridge primedBy) {
        var tnt = entity("minecraft:tnt");
        tnt.primedBy = primedBy;
        return (org.bukkit.entity.TNTPrimed) wrap(tnt);
    }

    /** WorldGuard judges an explosion by this; nobody behind it is a null source. */
    @Test
    void tntNobodyLitHasNoSourceAndNoKnownOrigin() {
        var tnt = tnt(null);

        assertThat(tnt.getType()).isEqualTo(EntityType.TNT);
        assertThat(tnt.getSource()).isNull();
        assertThat(tnt.getOrigin()).isNull();
    }

    @Test
    void theSourceOfTntIsTheUsualWrapperOfAnOnlinePlayer() {
        var player = bridge.connect("Lighter");
        var server = (ErisServer) Bukkit.getServer();

        Entity source = tnt(player).getSource();

        assertThat(source).isSameAs(server.objects().player(player));
    }

    @Test
    void theSourceOfTntCanBeAMob() {
        var mob = new FakeWorlds.FakeLiving(bridge, "minecraft:creeper", AT);

        assertThat(tnt(mob).getSource().getType()).isEqualTo(EntityType.CREEPER);
    }

    /** The game discards TNT before it explodes, which is when plugins ask. */
    @Test
    void removedTntStillHasItsSource() {
        var player = bridge.connect("Gone");
        var tnt = entity("minecraft:tnt");
        tnt.primedBy = player;
        tnt.alive = false;

        var source = ((org.bukkit.entity.TNTPrimed) wrap(tnt)).getSource();

        assertThat(source.getUniqueId()).isEqualTo(player.uuid());
    }

    @Test
    void theSourceOfTntWhoseOwnerLeftStillAnswers() {
        // Never connected: what the game holds after the player left.
        var departed = new FakeBridge.FakePlayer("Departed");
        departed.game = bridge;

        Player source = (Player) tnt(departed).getSource();

        assertThat(source.getUniqueId()).isEqualTo(departed.uuid());
        assertThat(source.hasPermission("worldguard.region.bypass")).isFalse();
        assertThat(source.hasMetadata("NPC")).isFalse();
        assertThat(source.getWorld()).isNotNull();
        assertThat(Bukkit.getOnlinePlayers()).noneMatch(p -> p.getName().equals("Departed"));
    }

    /** Under the facade plugins see a Craft object that forwards to a delegate it owns. */
    @Test
    void aRefusalNotedOnTheOwnerIsSeenThroughTheDelegate() {
        var server = (ErisServer) Bukkit.getServer();
        var painting = entity("minecraft:painting");
        var seen = new ErisPainting(server, painting);
        var delegate = new ErisPainting(server, painting);
        delegate.adoptedBy(seen);
        assertThat(delegate.isValid()).isTrue();

        ((ErisEntity) seen).notAdded();

        assertThat(delegate.isValid()).isFalse();
        assertThat(delegate.isInWorld()).isFalse();
    }

    /** A mod's subclass of the game's frame has a type of its own, and holds a stack. */
    @Test
    void aModsItemFrameIsAnItemFrameInItsEvents() {
        var frame = new FakeItems.FakeFrameEntity(bridge, "somemod:frame", AT);
        frame.stack = ItemSnapshot.of("minecraft:diamond", 1);
        List<EntityDamageEvent> damaged = record(EntityDamageEvent.class, event -> {});
        List<HangingBreakEvent> broken = record(HangingBreakEvent.class, event -> {});

        damage(frame, "minecraft:player_attack", null, 1);
        bridge.hangingBreak.fire(
                new HangingBreak(frame, HangingBreak.Cause.PHYSICS, Optional.empty()));

        assertThat(damaged.get(0).getEntity()).isInstanceOf(ItemFrame.class);
        assertThat(broken.get(0).getEntity()).isInstanceOf(ItemFrame.class);
    }

    /** WorldGuard reads this on every click on a frame. */
    @Test
    void theFrameItemIsTheStackItHoldsAndAirWhenEmpty() {
        var frame = new FakeItems.FakeFrameEntity(bridge, "minecraft:item_frame", AT);
        ItemFrame wrapper = (ItemFrame) wrap(frame);

        assertThat(wrapper.getItem().getType()).isEqualTo(Material.AIR);
        frame.stack = ItemSnapshot.of("minecraft:diamond", 1);
        assertThat(wrapper.getItem().getType()).isEqualTo(Material.DIAMOND);
    }

    @Test
    void aPlacementCarriesWhatPaperCarriesAndACancelReachesTheGame() {
        var player = bridge.connect("Placer");
        player.inventory().set(40, ItemSnapshot.of("minecraft:painting", 2));
        List<HangingPlaceEvent> seen =
                record(HangingPlaceEvent.class, event -> event.setCancelled(true));
        var painting = entity("minecraft:painting");
        var hook =
                new HangingPlace(
                        player, painting, WORLD, new BlockCoord(3, 70, 4), BlockSide.NORTH, true);

        bridge.hangingPlace.fire(hook);

        assertThat(hook.cancelled()).isTrue();
        HangingPlaceEvent event = seen.get(0);
        assertThat(event.getEntity()).isInstanceOf(Painting.class);
        assertThat(event.getEntity().getLocation().getBlockX()).isEqualTo(3);
        assertThat(event.getEntity().getWorld()).isNotNull();
        assertThat(event.getEntity().isValid()).isFalse();
        assertThat(event.getPlayer().getName()).isEqualTo("Placer");
        assertThat(event.getBlock().getX()).isEqualTo(3);
        assertThat(event.getBlockFace()).isEqualTo(BlockFace.NORTH);
        assertThat(event.getHand()).isEqualTo(org.bukkit.inventory.EquipmentSlot.OFF_HAND);
        assertThat(event.getItemStack().getType()).isEqualTo(Material.PAINTING);
        assertThat(event.getItemStack().getAmount()).isEqualTo(2);
    }

    @Test
    void aBreakWithoutARemoverIsTheBaseEventAndKeepsItsCause() {
        List<HangingBreakEvent> seen = record(HangingBreakEvent.class, event -> {});
        for (HangingBreak.Cause cause : HangingBreak.Cause.values()) {
            var hook = new HangingBreak(entity("minecraft:item_frame"), cause, Optional.empty());
            bridge.hangingBreak.fire(hook);
            assertThat(hook.cancelled()).isFalse();
        }

        assertThat(seen).noneMatch(e -> e instanceof HangingBreakByEntityEvent);
        assertThat(seen)
                .extracting(e -> e.getCause().name())
                .containsExactly("ENTITY", "EXPLOSION", "OBSTRUCTION", "PHYSICS", "DEFAULT");
    }

    @Test
    void aBreakByAnEntityHasTheRemoverAndTheExplosionCause() {
        var player = bridge.connect("Remover");
        List<HangingBreakEvent> seen =
                record(HangingBreakEvent.class, event -> event.setCancelled(true));
        var hook =
                new HangingBreak(
                        entity("minecraft:painting"),
                        HangingBreak.Cause.EXPLOSION,
                        Optional.of(player));

        bridge.hangingBreak.fire(hook);

        assertThat(hook.cancelled()).isTrue();
        HangingBreakByEntityEvent event = (HangingBreakByEntityEvent) seen.get(0);
        assertThat(event.getRemover()).isInstanceOf(Player.class);
        assertThat(event.getCause()).isEqualTo(HangingBreakEvent.RemoveCause.EXPLOSION);
    }

    @Test
    void aModsBlockAttachedEntityIsStillAHanging() {
        List<HangingBreakEvent> seen = record(HangingBreakEvent.class, event -> {});

        bridge.hangingBreak.fire(
                new HangingBreak(
                        entity("supplementaries:sconce"),
                        HangingBreak.Cause.PHYSICS,
                        Optional.empty()));

        assertThat(seen).hasSize(1);
        assertThat(seen.get(0).getEntity().getLocation().getBlockX()).isEqualTo(3);
    }

    @Test
    void anArrowOnAFrameIsDamageByTheArrowWithItsShooter() {
        var shooter = bridge.connect("Archer");
        var arrow = entity("minecraft:arrow");
        arrow.shooter = shooter.uuid();
        List<EntityDamageEvent> seen =
                record(EntityDamageEvent.class, event -> event.setCancelled(true));

        ObjectDamage hook = damage(entity("minecraft:item_frame"), "minecraft:arrow", arrow, 2);

        assertThat(hook.cancelled()).isTrue();
        EntityDamageByEntityEvent event = (EntityDamageByEntityEvent) seen.get(0);
        assertThat(event.getEntityType()).isEqualTo(EntityType.ITEM_FRAME);
        assertThat(event.getDamager()).isInstanceOf(Projectile.class);
        // Both plugins judge an arrow by who shot it.
        assertThat(((Projectile) event.getDamager()).getShooter()).isInstanceOf(Player.class);
        assertThat(event.getCause()).isEqualTo(DamageCause.PROJECTILE);
        assertThat(event.getDamage()).isEqualTo(2.0);
    }

    @Test
    void explosionsFollowPapersEventAndCause() {
        List<EntityDamageEvent> seen = record(EntityDamageEvent.class, event -> {});
        var crystal = entity("minecraft:end_crystal");

        damage(crystal, "minecraft:bad_respawn_point", null, 5);
        damage(crystal, "minecraft:explosion", entity("minecraft:tnt"), 5);
        damage(crystal, "minecraft:explosion", entity("minecraft:creeper"), 5);
        damage(crystal, "minecraft:generic", null, 5);

        assertThat(seen.get(0)).isInstanceOf(EntityDamageByBlockEvent.class);
        assertThat(((EntityDamageByBlockEvent) seen.get(0)).getDamager()).isNull();
        assertThat(seen)
                .extracting(EntityDamageEvent::getCause)
                .containsExactly(
                        DamageCause.BLOCK_EXPLOSION,
                        DamageCause.BLOCK_EXPLOSION,
                        DamageCause.ENTITY_EXPLOSION,
                        DamageCause.CUSTOM);
    }

    /** Paper: only an armor stand takes damage set to zero as a cancel. */
    @Test
    void zeroedDamageCancelsForAStandOnly() {
        record(EntityDamageEvent.class, event -> event.setDamage(0));
        var stand = new FakeWorlds.FakeLiving(bridge, "minecraft:armor_stand", AT);

        assertThat(damage(stand, "minecraft:player_attack", null, 1).cancelled()).isTrue();
        assertThat(
                        damage(entity("minecraft:end_crystal"), "minecraft:player_attack", null, 1)
                                .cancelled())
                .isFalse();
    }
}
