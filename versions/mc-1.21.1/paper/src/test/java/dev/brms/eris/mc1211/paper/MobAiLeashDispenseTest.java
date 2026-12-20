// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockDispense;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityCategory;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Vec3d;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.projectiles.BlockProjectileSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-027 in the Paper binding against a fake bridge: {@code Mob#getTarget/setTarget}, {@code
 * setAI}/{@code hasAI}, the {@code PaperLeashable} shapes (build 133), the block projectile source
 * and the {@code BlockDispenseEvent} mapping.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MobAiLeashDispenseTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 9, 70, 9, 0, 0);

    private final FakeBridge bridge = new FakeBridge();
    private final Listener listener = new Listener() {};
    private final List<BlockDispenseEvent> dispenses = new ArrayList<>();
    private volatile Consumer<BlockDispenseEvent> onDispense = e -> {};
    private PaperBinding binding;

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
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private static World world() {
        return Bukkit.getWorld("world");
    }

    private FakeWorlds.FakeLiving living(String type) {
        return new FakeWorlds.FakeLiving(bridge, type, AT);
    }

    private static Entity wrap(FakeWorlds.FakeEntity fake) {
        return world().getEntity(fake.uuid());
    }

    // --- target --------------------------------------------------------------------------------

    @Test
    void targetRoundTripsAndForeignArgumentsAreIgnored() {
        var zombie = living("minecraft:zombie");
        var cow = living("minecraft:cow");
        Mob mob = (Mob) wrap(zombie);
        LivingEntity victim = (LivingEntity) wrap(cow);

        assertThat(mob.getTarget()).isNull();
        mob.setTarget(victim);
        assertThat(zombie.target).isSameAs(cow);
        assertThat(mob.getTarget()).isSameAs(victim);

        // A dead or removed handle is stored as is (CraftMob has no liveness check).
        cow.alive = false;
        assertThat(mob.getTarget()).isSameAs(victim);

        // Not an Eris living wrapper: ignored, the previous target stays.
        LivingEntity foreign =
                (LivingEntity)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {LivingEntity.class},
                                (p, m, a) -> null);
        mob.setTarget(foreign);
        assertThat(mob.getTarget()).isSameAs(victim);

        mob.setTarget(null);
        assertThat(mob.getTarget()).isNull();
        assertThat(zombie.targetWrites).hasSize(2);
    }

    @Test
    void aModVetoIsASilentResult() {
        var zombie = living("minecraft:zombie");
        var cow = living("minecraft:cow");
        zombie.vetoTargets = true;
        Mob mob = (Mob) wrap(zombie);
        mob.setTarget((LivingEntity) wrap(cow));
        assertThat(mob.getTarget()).isNull();
    }

    @Test
    void targetWorksOnEveryMobShapeAndAiFollowsMob() {
        for (String type :
                new String[] {"minecraft:wolf", "minecraft:villager", "minecraft:ghast"}) {
            var fake = living(type);
            var other = living("minecraft:cow");
            Mob mob = (Mob) wrap(fake);
            mob.setTarget((LivingEntity) wrap(other));
            assertThat(mob.getTarget()).isSameAs(wrap(other));
        }
        var stand = living("minecraft:armor_stand");
        stand.categoryOverride = EntityCategory.OTHER;
        LivingEntity notMob = (LivingEntity) wrap(stand);
        assertThat(notMob.hasAI()).isFalse();
        notMob.setAI(true);
        assertThat(notMob.hasAI()).isFalse();

        var pig = living("minecraft:pig");
        Mob mob = (Mob) wrap(pig);
        assertThat(mob.hasAI()).isTrue();
        mob.setAI(false);
        assertThat(pig.noAi).isTrue();
        assertThat(mob.hasAI()).isFalse();
        mob.setAI(true);
        assertThat(mob.hasAI()).isTrue();
    }

    @Test
    void offThreadSetAiIsQueuedAndOffThreadTargetWriteToo() throws Exception {
        var pig = living("minecraft:pig");
        var cow = living("minecraft:cow");
        Mob mob = (Mob) wrap(pig);
        Thread t =
                new Thread(() -> {
                    mob.setAI(false);
                    mob.setTarget((LivingEntity) wrap(cow));
                });
        t.start();
        t.join();
        assertThat(pig.noAi).isFalse();
        bridge.tick(1);
        assertThat(pig.noAi).isTrue();
        assertThat(pig.target).isSameAs(cow);
    }

    // --- leash ---------------------------------------------------------------------------------

    @Test
    void leashFollowsPaperLeashable() {
        var cow = living("minecraft:cow");
        var holder = living("minecraft:pig");
        Mob mob = (Mob) wrap(cow);

        assertThat(mob.isLeashed()).isFalse();
        assertThatThrownBy(mob::getLeashHolder)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Entity not leashed");
        // Clearing an unleashed mob answers false and drops nothing.
        assertThat(mob.setLeashHolder(null)).isFalse();
        assertThat(cow.leashCalls).isEmpty();

        assertThat(mob.setLeashHolder(wrap(holder))).isTrue();
        assertThat(mob.isLeashed()).isTrue();
        assertThat(mob.getLeashHolder()).isSameAs(wrap(holder));

        // Re-leash to another holder: silent unleash first, then leash.
        var other = living("minecraft:sheep");
        cow.leashCalls.clear();
        assertThat(mob.setLeashHolder(wrap(other))).isTrue();
        assertThat(cow.leashCalls).containsExactly("drop", "leash:" + other.uuid());
        assertThat(mob.getLeashHolder()).isSameAs(wrap(other));

        // A dead holder is refused and the existing leash stays.
        var dead = living("minecraft:pig");
        dead.alive = false;
        assertThat(mob.setLeashHolder(wrap(dead))).isFalse();
        assertThat(mob.getLeashHolder()).isSameAs(wrap(other));

        assertThat(mob.setLeashHolder(null)).isTrue();
        assertThat(mob.isLeashed()).isFalse();
    }

    @Test
    void aNonLeashableLivingEntityKeepsPaperAnswersAndASetThrowsOffThread() throws Exception {
        var stand = living("minecraft:armor_stand");
        stand.categoryOverride = EntityCategory.OTHER;
        var holder = living("minecraft:pig");
        LivingEntity living = (LivingEntity) wrap(stand);
        assertThat(living.isLeashed()).isFalse();
        assertThatThrownBy(living::getLeashHolder)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Entity not leashed");
        assertThat(living.setLeashHolder(wrap(holder))).isFalse();

        var cow = living("minecraft:cow");
        Mob mob = (Mob) wrap(cow);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread t =
                new Thread(() -> {
                    try {
                        mob.setLeashHolder(wrap(holder));
                    } catch (Throwable e) {
                        failure.set(e);
                    }
                });
        t.start();
        t.join();
        assertThat(failure.get())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Asynchronous leash!");
        assertThat(cow.leashedTo).isNull();
    }

    // --- block projectile source ---------------------------------------------------------------

    @Test
    void aDispensedProjectileAnswersTheBlockSource() {
        var arrow = new FakeWorlds.FakeEntity(bridge, "minecraft:arrow", AT);
        arrow.dispenser = new BlockRef("minecraft:overworld", new BlockCoord(4, 62, 4));
        Projectile projectile = (Projectile) wrap(arrow);

        assertThat(projectile.getShooter()).isInstanceOf(BlockProjectileSource.class);
        BlockProjectileSource source = (BlockProjectileSource) projectile.getShooter();
        assertThat(source.getBlock().getX()).isEqualTo(4);
        assertThat(source.getBlock().getY()).isEqualTo(62);
        assertThat(source.getBlock().getWorld()).isSameAs(world());
        assertThat(projectile.getShooter()).isSameAs(source);
        assertThatThrownBy(() -> source.launchProjectile(org.bukkit.entity.Arrow.class))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("launchProjectile");

        // An owner entity wins and clears the block entry; a projectile with neither is null.
        var archer = living("minecraft:skeleton");
        projectile.setShooter((LivingEntity) wrap(archer));
        assertThat(arrow.dispenser).isNull();
        assertThat(projectile.getShooter()).isSameAs(wrap(archer));
        var plain = new FakeWorlds.FakeEntity(bridge, "minecraft:arrow", AT);
        assertThat(((Projectile) wrap(plain)).getShooter()).isNull();
    }

    // --- BlockDispenseEvent --------------------------------------------------------------------

    private void listen() {
        if (!dispenses.isEmpty() || bridge.blocks.dispenseHook.hasSubscribers()) {
            return;
        }
        Bukkit.getPluginManager()
                .registerEvent(
                        BlockDispenseEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> {
                            BlockDispenseEvent e = (BlockDispenseEvent) event;
                            dispenses.add(e);
                            onDispense.accept(e);
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    @Test
    void dispenseIsSubscribedOnlyWhileAPluginListensAndMapsCancelItemAndVelocity() {
        assertThat(bridge.blocks.dispenseHook.hasSubscribers()).isFalse();
        listen();
        assertThat(bridge.blocks.dispenseHook.hasSubscribers()).isTrue();

        var pos = new BlockCoord(3, 62, 3);
        BlockDispense plain =
                new BlockDispense(
                        "minecraft:overworld",
                        pos,
                        ItemSnapshot.of("minecraft:arrow", 1),
                        new Vec3d(0, 0, 1));
        onDispense = e -> {};
        dispenses.clear();
        bridge.blocks.dispenseHook.fire(plain);
        assertThat(dispenses).hasSize(1);
        BlockDispenseEvent seen = dispenses.get(0);
        assertThat(seen.getBlock().getY()).isEqualTo(62);
        assertThat(seen.getItem().getType()).isEqualTo(Material.ARROW);
        assertThat(seen.getItem().getAmount()).isEqualTo(1);
        assertThat(seen.getVelocity().getZ()).isEqualTo(1.0);
        assertThat(plain.cancelled()).isFalse();
        assertThat(plain.item().typeKey()).isEqualTo("minecraft:arrow");
        assertThat(plain.velocity()).isEqualTo(new Vec3d(0, 0, 1));

        BlockDispense edited =
                new BlockDispense(
                        "minecraft:overworld",
                        pos,
                        ItemSnapshot.of("minecraft:arrow", 1),
                        new Vec3d(0, 0, 1));
        onDispense =
                e -> {
                    e.setCancelled(true);
                    e.setItem(new ItemStack(Material.STONE, 5));
                    e.setVelocity(new org.bukkit.util.Vector(1, 2, 3));
                };
        bridge.blocks.dispenseHook.fire(edited);
        assertThat(edited.cancelled()).isTrue();
        assertThat(edited.item().typeKey()).isEqualTo("minecraft:stone");
        assertThat(edited.velocity()).isEqualTo(new Vec3d(1, 2, 3));
        onDispense = e -> {};
    }
}
