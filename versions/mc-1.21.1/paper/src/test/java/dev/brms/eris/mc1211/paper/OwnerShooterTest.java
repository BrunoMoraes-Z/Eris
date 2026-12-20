// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.EntityCategory;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerQuit;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-025 in the Paper binding against a fake bridge: owner, tamed state and shooter, their Paper
 * semantics (checked with {@code javap} on build 133), the modded-key mapping through the category,
 * and the player wrapper hardening.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OwnerShooterTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 9, 70, 9, 0, 0);

    private final FakeBridge bridge = new FakeBridge();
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

    @Test
    void ownerAndTamedStateFollowPaper() {
        var owner = bridge.connect("Ownerella");
        var wolf = new FakeWorlds.FakeLiving(bridge, "minecraft:wolf", AT);
        Tameable pet = (Tameable) world().getEntity(wolf.uuid());

        assertThat(pet.isTamed()).isFalse();
        assertThat(pet.getOwner()).isNull();
        assertThat(pet.getOwnerUniqueId()).isNull();

        // setOwner tames and sets the owner; the owner is the online player (same object).
        pet.setOwner(Bukkit.getPlayer(owner.uuid()));
        assertThat(pet.isTamed()).isTrue();
        assertThat(pet.getOwnerUniqueId()).isEqualTo(owner.uuid());
        assertThat(pet.getOwner()).isSameAs(Bukkit.getPlayer(owner.uuid()));

        // An owner who is offline is an offline player, not null.
        UUID away = UUID.randomUUID();
        wolf.owner = away;
        assertThat(pet.getOwner()).isNotNull();
        assertThat(pet.getOwner().getUniqueId()).isEqualTo(away);

        // Untaming clears the owner.
        pet.setTamed(false);
        assertThat(pet.isTamed()).isFalse();
        assertThat(pet.getOwner()).isNull();

        // setOwner(null) untames and clears.
        pet.setOwner(Bukkit.getPlayer(owner.uuid()));
        pet.setOwner(null);
        assertThat(pet.isTamed()).isFalse();
        assertThat(pet.getOwnerUniqueId()).isNull();
    }

    @Test
    void shooterResolvesToTheLivingEntityAndNullWhenUnknown() {
        var archer = bridge.connect("Archer");
        var arrow = new FakeWorlds.FakeEntity(bridge, "minecraft:arrow", AT);
        Projectile projectile = (Projectile) world().getEntity(arrow.uuid());

        assertThat(projectile.getShooter()).isNull();
        assertThat(projectile.getOwnerUniqueId()).isNull();

        Player shooter = Bukkit.getPlayer(archer.uuid());
        projectile.setShooter(shooter);
        assertThat(arrow.shooter).isEqualTo(archer.uuid());
        assertThat(projectile.getShooter()).isSameAs(shooter);
        assertThat(projectile.getOwnerUniqueId()).isEqualTo(archer.uuid());

        // A shooter the game set that does not resolve reads as null (Paper's unknown shooter);
        // the UUID stays. A fresh projectile, so nothing is cached from the call above.
        var stray = new FakeWorlds.FakeEntity(bridge, "minecraft:arrow", AT);
        stray.shooter = UUID.randomUUID();
        Projectile unknown = (Projectile) world().getEntity(stray.uuid());
        assertThat(unknown.getShooter()).isNull();
        assertThat(unknown.getOwnerUniqueId()).isEqualTo(stray.shooter);

        // Paper keeps the very object it was given, and a source that is not a server entity
        // (a block source, a plugin's own object) clears the owner.
        org.bukkit.projectiles.ProjectileSource foreign =
                new org.bukkit.projectiles.ProjectileSource() {
                    @Override
                    public <T extends Projectile> T launchProjectile(Class<? extends T> type) {
                        return null;
                    }

                    @Override
                    public <T extends Projectile> T launchProjectile(
                            Class<? extends T> type, org.bukkit.util.Vector velocity) {
                        return null;
                    }

                    @Override
                    public <T extends Projectile> T launchProjectile(
                            Class<? extends T> type,
                            org.bukkit.util.Vector velocity,
                            java.util.function.Consumer<? super T> function) {
                        return null;
                    }
                };
        unknown.setShooter(foreign);
        assertThat(unknown.getShooter()).isSameAs(foreign);
        assertThat(stray.shooter).isNull();
        assertThat(unknown.getOwnerUniqueId()).isNull();

        // A living mob shooter resolves too; null clears.
        var skeleton = new FakeWorlds.FakeLiving(bridge, "minecraft:skeleton", AT);
        Entity mob = world().getEntity(skeleton.uuid());
        projectile.setShooter((org.bukkit.projectiles.ProjectileSource) mob);
        assertThat(projectile.getShooter()).isSameAs(mob);
        projectile.setShooter(null);
        assertThat(arrow.shooter).isNull();
    }

    @Test
    void moddedKeysTakeTheirInterfacesFromTheCategory() {
        java.util.function.BiFunction<EntityCategory, Boolean, Entity> modded =
                (category, tameable) -> {
                    var fake = new FakeWorlds.FakeLiving(bridge, "create:thing", AT);
                    fake.categoryOverride = category;
                    fake.tameableOverride = tameable;
                    return world().getEntity(fake.uuid());
                };
        assertThat(modded.apply(EntityCategory.MONSTER, false))
                .isInstanceOf(org.bukkit.entity.Monster.class)
                .isInstanceOf(org.bukkit.entity.Creature.class);
        assertThat(modded.apply(EntityCategory.ANIMAL, false))
                .isInstanceOf(org.bukkit.entity.Animals.class)
                .isNotInstanceOf(Tameable.class);
        assertThat(modded.apply(EntityCategory.ANIMAL, true)).isInstanceOf(Tameable.class);
        assertThat(modded.apply(EntityCategory.CREATURE, false))
                .isInstanceOf(org.bukkit.entity.Creature.class)
                .isNotInstanceOf(org.bukkit.entity.Animals.class);
        assertThat(modded.apply(EntityCategory.MOB, false))
                .isInstanceOf(org.bukkit.entity.Mob.class)
                .isNotInstanceOf(org.bukkit.entity.Creature.class);
        assertThat(modded.apply(EntityCategory.OTHER, false))
                .isNotInstanceOf(org.bukkit.entity.Mob.class);

        var bolt = new FakeWorlds.FakeEntity(bridge, "create:bolt", AT);
        bolt.categoryOverride = EntityCategory.PROJECTILE;
        assertThat(world().getEntity(bolt.uuid())).isInstanceOf(Projectile.class);
    }

    @Test
    void aLateCallerAfterTheQuitGetsADetachedWrapperThatIsNeverCached() {
        var leaver = bridge.connect("Leaver");
        Player wrapped = Bukkit.getPlayer(leaver.uuid());
        assertThat(wrapped).isNotNull();
        assertThat(((ErisServer) Bukkit.getServer()).objects().isWrapped(leaver.uuid())).isTrue();

        bridge.quit.fire(new PlayerQuit(leaver));
        bridge.online.remove(leaver);
        assertThat(((ErisServer) Bukkit.getServer()).objects().isWrapped(leaver.uuid())).isFalse();

        // The command tree resend asks for a sender after the quit.
        var late = ((ErisServer) Bukkit.getServer()).objects().sender(leaver);
        assertThat(late).isInstanceOf(Player.class);
        assertThat(late).isNotSameAs(wrapped);
        assertThat(late.hasPermission("some.node")).isFalse(); // answered by the bridge, no throw
        assertThat(((ErisServer) Bukkit.getServer()).objects().isWrapped(leaver.uuid())).isFalse();
        assertThat(Bukkit.getOnlinePlayers()).extracting(Player::getName).doesNotContain("Leaver");
    }

    @Test
    void anOffThreadCallForAJoinAdmittedPlayerReturnsTheCachedInstance() throws Exception {
        var joined = bridge.connect("Joiner");
        ErisObjects objects = ((ErisServer) Bukkit.getServer()).objects();
        Player onMain = objects.player(joined);
        assertThat(objects.isWrapped(joined.uuid())).isTrue();

        java.util.concurrent.atomic.AtomicReference<Object> seen =
                new java.util.concurrent.atomic.AtomicReference<>();
        Thread worker = new Thread(() -> seen.set(objects.player(joined)));
        worker.start();
        worker.join();
        assertThat(seen.get()).isSameAs(onMain);
    }
}
