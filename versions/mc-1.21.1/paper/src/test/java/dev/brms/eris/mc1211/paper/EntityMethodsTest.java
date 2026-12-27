// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.AttributeBridge;
import dev.brms.eris.bridge.AttributeModifierInfo;
import dev.brms.eris.bridge.DamageRequest;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDamage;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-066 track E: the binding of the entity and attribute calls, against the fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal", "unchecked"}) // the legacy calls plugins make
class EntityMethodsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin plugin;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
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

    @AfterAll
    void stop() {
        binding.close();
    }

    /** An attribute with plain fields. */
    private static final class FakeAttribute implements AttributeBridge {
        final String key;
        double base = 20;
        final List<AttributeModifierInfo> modifiers = new ArrayList<>();
        final List<String> writes = new ArrayList<>();

        FakeAttribute(String key) {
            this.key = key;
        }

        @Override
        public String key() {
            return key;
        }

        @Override
        public double baseValue() {
            return base;
        }

        @Override
        public void setBaseValue(double value) {
            base = value;
            writes.add("base " + value);
        }

        @Override
        public double value() {
            return base;
        }

        @Override
        public double defaultValue() {
            return 20;
        }

        @Override
        public List<AttributeModifierInfo> modifiers() {
            return List.copyOf(modifiers);
        }

        @Override
        public void addModifier(AttributeModifierInfo modifier, boolean persistent) {
            writes.add("add " + modifier.key() + " " + persistent);
            modifiers.add(modifier);
        }

        @Override
        public boolean removeModifier(String modifierKey) {
            writes.add("remove " + modifierKey);
            return modifiers.removeIf(m -> m.key().equals(modifierKey));
        }
    }

    /** A living entity with the ADR-066 members recording what reaches the game. */
    private static class Living extends FakeWorlds.FakeLiving {
        final FakeAttribute health = new FakeAttribute("minecraft:generic.max_health");
        final Set<String> tags = new LinkedHashSet<>();
        final List<String> calls = new ArrayList<>();
        Boolean pickUp;
        DamageRequest damaged;

        Living(FakeBridge game, String type) {
            super(game, type, new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0));
        }

        @Override
        public Optional<AttributeBridge> attribute(String key) {
            return key.equals(health.key) ? Optional.of(health) : Optional.empty();
        }

        @Override
        public void heal(double amount, HealthRegain.Cause cause) {
            calls.add("heal " + amount + " " + cause);
        }

        @Override
        public void damage(double amount, DamageRequest source) {
            damaged = source;
        }

        @Override
        public Set<String> scoreboardTags() {
            return Set.copyOf(tags);
        }

        @Override
        public boolean addScoreboardTag(String tag) {
            return tags.add(tag);
        }

        @Override
        public boolean removeScoreboardTag(String tag) {
            return tags.remove(tag);
        }

        @Override
        public Optional<Boolean> canPickUpItems() {
            return Optional.ofNullable(pickUp);
        }

        @Override
        public boolean setCanPickUpItems(boolean value) {
            pickUp = value;
            return true;
        }

        @Override
        public void setAbsorption(double amount) {
            calls.add("absorption " + amount);
        }

        @Override
        public void knockback(double strength, double x, double z) {
            calls.add("knockback " + strength);
        }

        @Override
        public void setKiller(PlayerBridge player) {
            calls.add("killer " + player);
        }

        @Override
        public void setTicksLived(int ticks) {
            calls.add("ticks " + ticks);
        }
    }

    private Living living(String type) {
        return new Living(bridge, type);
    }

    private LivingEntity wrap(EntityBridge entity) {
        return (LivingEntity) ((ErisServer) Bukkit.getServer()).objects().entity(entity);
    }

    @Test
    void aMaxHealthBelowTheHealthLowersIt() {
        Living zombie = living("minecraft:zombie");
        zombie.health.base = 20;
        LivingEntity entity = wrap(zombie);
        entity.setHealth(20);

        entity.setMaxHealth(8);
        assertThat(zombie.health.base).isEqualTo(8);
        assertThat(zombie.health()).isEqualTo(8);

        entity.resetMaxHealth();
        assertThat(zombie.health.base).isEqualTo(20);
        assertThat(zombie.health()).isEqualTo(8);
        assertThatThrownBy(() -> entity.setMaxHealth(0))
                .hasMessage("Max health amount (0.0) must be greater than 0");
    }

    @Test
    void attributesAreNullWhenTheEntityLacksThem() {
        LivingEntity entity = wrap(living("minecraft:zombie"));
        assertThat(entity.getAttribute(Attribute.GENERIC_MAX_HEALTH).getAttribute())
                .isEqualTo(Attribute.GENERIC_MAX_HEALTH);
        assertThat(entity.getAttribute(Attribute.GENERIC_ATTACK_DAMAGE)).isNull();
        assertThatThrownBy(() -> entity.getAttribute(null)).hasMessage("attribute");
    }

    @Test
    void modifiersAreKeyedAndOldUuidsBecomeKeys() {
        Living zombie = living("minecraft:zombie");
        AttributeInstance health = wrap(zombie).getAttribute(Attribute.GENERIC_MAX_HEALTH);
        UUID random = UUID.randomUUID();
        zombie.health.modifiers.add(
                new AttributeModifierInfo(
                        "minecraft:" + random, 2, AttributeModifierInfo.Operation.ADD_VALUE));

        assertThat(health.getModifier(random).getAmount()).isEqualTo(2);
        // Paper's AttributeMappings: the sprinting modifier's old id.
        health.removeModifier(UUID.fromString("662a6b8d-da3e-4c1c-8813-96ea6097278d"));
        assertThat(zombie.health.writes).contains("remove minecraft:sprinting");
        health.removeModifier(random);
        assertThat(zombie.health.modifiers).isEmpty();

        AttributeModifier modifier =
                new AttributeModifier(
                        NamespacedKey.fromString("eris:a"),
                        3,
                        AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        health.addModifier(modifier);
        health.addTransientModifier(modifier);
        assertThat(zombie.health.writes).contains("add eris:a true", "add eris:a false");
        assertThat(health.getModifiers())
                .extracting(m -> m.getOperation())
                .contains(AttributeModifier.Operation.MULTIPLY_SCALAR_1);
        assertThatThrownBy(() -> health.addModifier(null)).hasMessage("modifier");
        assertThatThrownBy(() -> health.getModifier((UUID) null)).hasMessage("UUID cannot be null");
    }

    @Test
    void theTagSetWritesThrough() {
        Living zombie = living("minecraft:zombie");
        LivingEntity entity = wrap(zombie);
        Set<String> tags = entity.getScoreboardTags();
        assertThat(entity.addScoreboardTag("one")).isTrue();
        assertThat(entity.addScoreboardTag("one")).isFalse();
        tags.add("two");
        assertThat(tags).containsExactlyInAnyOrder("one", "two");
        tags.removeIf("one"::equals);
        assertThat(zombie.tags).containsExactly("two");
        tags.clear();
        assertThat(zombie.tags).isEmpty();
        assertThat(entity.removeScoreboardTag("two")).isFalse();
    }

    @Test
    void healCarriesItsReason() {
        Living zombie = living("minecraft:zombie");
        LivingEntity entity = wrap(zombie);
        entity.heal(2);
        entity.heal(3, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.MAGIC_REGEN);
        entity.heal(4, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.MAGIC);
        assertThat(zombie.calls)
                .containsExactly("heal 2.0 CUSTOM", "heal 3.0 MAGIC_REGEN", "heal 4.0 MAGIC");
    }

    @Test
    void argumentsAreCheckedAsOnPaper() {
        Living zombie = living("minecraft:zombie");
        LivingEntity entity = wrap(zombie);
        assertThatThrownBy(() -> entity.setAbsorptionAmount(-1))
                .hasMessage("amount < 0 or non-finite");
        assertThatThrownBy(() -> entity.setAbsorptionAmount(Double.NaN))
                .hasMessage("amount < 0 or non-finite");
        assertThatThrownBy(() -> entity.knockback(0, 1, 1))
                .hasMessage("Knockback strength must be > 0");
        assertThatThrownBy(() -> entity.setTicksLived(0))
                .hasMessage("Age value (0) must be greater than 0");
        assertThatThrownBy(() -> entity.attack(null)).hasMessage("target == null");
        assertThatThrownBy(() -> entity.damage(1, (DamageSource) null))
                .hasMessage("damageSource cannot be null");
        assertThat(zombie.calls).isEmpty();
    }

    @Test
    void aPlayerAlwaysPicksUpAndAMobHasASwitch() {
        Living zombie = living("minecraft:zombie");
        zombie.pickUp = false;
        LivingEntity mob = wrap(zombie);
        mob.setCanPickupItems(true);
        assertThat(mob.getCanPickupItems()).isTrue();

        bridge.connect("Picker");
        LivingEntity player = Bukkit.getPlayer("Picker");
        assertThat(player.getCanPickupItems()).isTrue();
        player.setCanPickupItems(true);
        assertThatThrownBy(() -> player.setCanPickupItems(false))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(player.getEyeHeight(true)).isEqualTo(1.62);
    }

    @Test
    void offTheServerThreadWritesAreQueued() {
        Living zombie = living("minecraft:zombie");
        LivingEntity entity = wrap(zombie);
        CompletableFuture.runAsync(
                        () -> {
                            entity.setAbsorptionAmount(2);
                            entity.knockback(1, 1, 1);
                        })
                .join();
        assertThat(zombie.calls).isEmpty();
        ((ErisServer) Bukkit.getServer()).mainQueue().drain();
        assertThat(zombie.calls).containsExactly("absorption 2.0", "knockback 1.0");
        assertThatThrownBy(() ->
                        CompletableFuture.supplyAsync(() -> entity.getNearbyEntities(1, 1, 1))
                                .join())
                .hasRootCauseMessage("Asynchronous getNearbyEntities!");
    }

    @Test
    void theSwitchOfAnEntityWithoutOneIsLeftAlone() {
        Living gone = living("minecraft:zombie");
        gone.pickUp = null; // a mob that is gone answers nothing
        LivingEntity entity = wrap(gone);
        entity.setCanPickupItems(true);
        entity.setCanPickupItems(false);
        assertThat(gone.pickUp).isNull();
    }

    @Test
    void aDamageSourceCarriesTypeEntitiesAndPlace() {
        Living zombie = living("minecraft:zombie");
        Living skeleton = living("minecraft:skeleton");
        Living arrow = living("minecraft:armor_stand");
        LivingEntity victim = wrap(zombie);
        DamageType type = damageType("minecraft:arrow");

        assertThatThrownBy(
                        () -> DamageSource.builder(type).withCausingEntity(wrap(skeleton)).build())
                .hasMessage("Direct entity must be set if causing entity is set");
        DamageSource source =
                DamageSource.builder(type)
                        .withCausingEntity(wrap(skeleton))
                        .withDirectEntity(wrap(arrow))
                        .build();
        assertThat(source.isIndirect()).isTrue();
        assertThat(source.getDamageLocation()).isNull();
        assertThat(source.getSourceLocation()).isNotNull();
        victim.damage(3, source);
        assertThat(zombie.damaged.damageTypeKey()).isEqualTo("minecraft:arrow");
        assertThat(zombie.damaged.direct().uuid()).isEqualTo(arrow.uuid());
        assertThat(zombie.damaged.causing().uuid()).isEqualTo(skeleton.uuid());
        assertThat(zombie.damaged.position()).isNull();

        Location at = new Location(Bukkit.getWorlds().get(0), 4, 5, 6);
        victim.damage(3, DamageSource.builder(type).withDamageLocation(at).build());
        assertThat(zombie.damaged.position().x()).isEqualTo(4);
        assertThat(zombie.damaged.direct()).isNull();
    }

    /** The constants resolve through the registry, which the fake server does not fill. */
    private static DamageType damageType(String key) {
        return new ErisDamageType(NamespacedKey.fromString(key));
    }

    @Test
    void theLastDamageCauseIsTheLastEventNotCancelled() {
        Living zombie = living("minecraft:zombie");
        LivingEntity entity = wrap(zombie);
        assertThat(entity.getLastDamageCause()).isNull();
        boolean[] cancel = {false};
        Listener listener = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        EntityDamageEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> ((EntityDamageEvent) event).setCancelled(cancel[0]),
                        plugin);
        try {
            bridge.blocks.damageHook.fire(
                    new EntityDamage(
                            zombie, "minecraft:fall", Optional.empty(), Optional.empty(), 2));
            EntityDamageEvent first = entity.getLastDamageCause();
            assertThat(first.getCause()).isEqualTo(EntityDamageEvent.DamageCause.FALL);
            cancel[0] = true;
            bridge.blocks.damageHook.fire(
                    new EntityDamage(
                            zombie, "minecraft:drown", Optional.empty(), Optional.empty(), 2));
            assertThat(entity.getLastDamageCause()).isSameAs(first);
            entity.setLastDamageCause(null);
            assertThat(entity.getLastDamageCause()).isNull();
        } finally {
            org.bukkit.event.HandlerList.unregisterAll(listener);
        }
    }

    @Test
    void theSightCallsRayTraceTheWorldFromTheEyes() {
        Living zombie = living("minecraft:zombie");
        List<String> rays = new ArrayList<>();
        World world =
                (World)
                        Proxy.newProxyInstance(
                                World.class.getClassLoader(),
                                new Class<?>[] {World.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("rayTraceBlocks")) {
                                        rays.add(args[2] + " " + args[3] + " " + args[4]);
                                    }
                                    return null;
                                });
        ErisLivingEntity entity =
                new ErisLivingEntity((ErisServer) Bukkit.getServer(), zombie) {
                    @Override
                    public World getWorld() {
                        return world;
                    }

                    @Override
                    public Location getEyeLocation() {
                        return new Location(world, 0, 1, 0).setDirection(new Vector(1, 0, 0));
                    }
                };

        assertThat(entity.getTargetBlockExact(7)).isNull();
        assertThat(entity.getTargetBlockFace(8, FluidCollisionMode.ALWAYS)).isNull();
        assertThat(
                        entity.getTargetBlock(
                                9,
                                com.destroystokyo.paper.block.TargetBlockInfo.FluidMode
                                        .SOURCE_ONLY))
                .isNull();
        assertThat(entity.getTargetBlockInfo(6)).isNull();
        assertThat(rays)
                .containsExactly(
                        "7.0 NEVER false",
                        "8.0 ALWAYS false",
                        "9.0 SOURCE_ONLY false",
                        "6.0 NEVER false");
    }
}
