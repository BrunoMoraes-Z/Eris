// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every read of every entity type: a listener that meets an exception does not cancel, so a read
 * that throws can lift a protection. A new type or a new API member lands here; the members that
 * may still throw are listed, and the list must stay exact.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class EntityReadsTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 4, 64, 4, 0, 0);

    /**
     * Still throwing, as {@code Interface#method}: an invented answer could mislead a protection,
     * or cost an item where a plugin reads and then removes or hands out (ADR-071, "Reads of
     * entities"). They wait for their contracts; the podium is Paper's own field.
     */
    private static final Set<String> STILL_THROWING =
            Set.of(
                    "AbstractArrow#getAttachedBlock",
                    "AbstractArrow#getDamage",
                    "AbstractArrow#getItem",
                    "AbstractArrow#getItemStack",
                    "AbstractArrow#getPickupStatus",
                    "AbstractArrow#isInBlock",
                    "ArmorStand#getDisabledSlots",
                    "ArmorStand#hasEquipmentLock",
                    "ArmorStand#isMarker",
                    "ArmorStand#isSlotDisabled",
                    "ArmorStand#isSmall",
                    "ArmorStand#isVisible",
                    "Creeper#getIgniter",
                    "Creeper#isPowered",
                    "EnderDragon#getPodium",
                    "Enderman#getCarriedBlock",
                    "Enderman#getCarriedMaterial",
                    "Entity#getAsString",
                    "Entity#getEntitySpawnReason",
                    "Entity#getPistonMoveReaction",
                    "Entity#getPose",
                    "Entity#getSpawnCategory",
                    "Entity#getSwimHighSpeedSplashSound",
                    "Entity#getSwimSound",
                    "Entity#getSwimSplashSound",
                    "Entity#getTrackedBy",
                    "Entity#getTrackedPlayers",
                    "Entity#hasNoPhysics",
                    "Entity#isInBubbleColumn",
                    "Entity#isInPowderedSnow",
                    "Entity#isInRain",
                    "Entity#isInWaterOrBubbleColumn",
                    "Entity#isInWaterOrRain",
                    "Entity#isInWaterOrRainOrBubbleColumn",
                    "Entity#isInvisible",
                    "Entity#isTicking",
                    "FallingBlock#canHurtEntities",
                    "FallingBlock#getBlockData",
                    "FallingBlock#getBlockState",
                    "FallingBlock#getDamagePerBlock",
                    "FallingBlock#getMaterial",
                    "FallingBlock#getMaxDamage",
                    "Firework#getFireworkMeta",
                    "Firework#getItem",
                    "Item#getOwner",
                    "Item#getThrower",
                    "Item#isUnlimitedLifetime",
                    "ItemFrame#getItemDropChance",
                    "ItemFrame#isFixed",
                    "ItemFrame#isVisible",
                    "LivingEntity#canBreatheUnderwater",
                    "LivingEntity#canUseEquipmentSlot",
                    "LivingEntity#getActiveItem",
                    "LivingEntity#getActiveItemHand",
                    "LivingEntity#getActiveItemRemainingTime",
                    "LivingEntity#getActiveItemUsedTime",
                    "LivingEntity#getArrowCooldown",
                    "LivingEntity#getBeeStingerCooldown",
                    "LivingEntity#getBeeStingersInBody",
                    "LivingEntity#getBodyYaw",
                    "LivingEntity#getCategory",
                    "LivingEntity#getDeathSound",
                    "LivingEntity#getDrinkingSound",
                    "LivingEntity#getEatingSound",
                    "LivingEntity#getFallDamageSound",
                    "LivingEntity#getFallDamageSoundBig",
                    "LivingEntity#getFallDamageSoundSmall",
                    "LivingEntity#getForwardsMovement",
                    "LivingEntity#getHurtDirection",
                    "LivingEntity#getHurtSound",
                    "LivingEntity#getItemInUse",
                    "LivingEntity#getItemInUseTicks",
                    "LivingEntity#getMemory",
                    "LivingEntity#getNextArrowRemoval",
                    "LivingEntity#getNextBeeStingerRemoval",
                    "LivingEntity#getNoActionTicks",
                    "LivingEntity#getSidewaysMovement",
                    "LivingEntity#getUpwardsMovement",
                    "LivingEntity#hasActiveItem",
                    "LivingEntity#isInvisible",
                    "LivingEntity#isJumping",
                    "LootableInventory#canPlayerLoot",
                    "LootableInventory#getLastFilled",
                    "LootableInventory#getLastLooted",
                    "LootableInventory#getNextRefill",
                    "LootableInventory#hasBeenFilled",
                    "LootableInventory#hasPendingRefill",
                    "LootableInventory#hasPlayerLooted",
                    "LootableInventory#isRefillEnabled",
                    "Mob#getAmbientSound",
                    "Mob#getHeadRotationSpeed",
                    "Mob#getMaxHeadPitch",
                    "Mob#getPathfinder",
                    "Mob#getPossibleExperienceReward",
                    "Mob#isAggressive",
                    "Mob#isInDaylight",
                    "Mob#isLeftHanded",
                    "Painting#getArt",
                    "ThrowableProjectile#getItem",
                    "Trident#getDamage",
                    "Trident#getLoyaltyLevel",
                    "Trident#hasGlint",
                    "TropicalFish#getBodyColor",
                    "TropicalFish#getPattern",
                    "TropicalFish#getPatternColor",
                    "Villager#getProfession",
                    "Villager#getVillagerExperience",
                    "Villager#getVillagerLevel",
                    "Villager#getVillagerType");

    private final FakeBridge game = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        binding =
                new PaperBinding(
                        game,
                        getClass().getClassLoader(),
                        Files.createDirectories(tmp.resolve("plugins")),
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @Test
    void theReadsThatStillThrowAreTheListedOnes() {
        ErisServer server = (ErisServer) Bukkit.getServer();
        Set<String> throwing = new TreeSet<>();
        int types = 0;
        for (EntityType type : EntityType.values()) {
            if (type == EntityType.UNKNOWN
                    || type == EntityType.PLAYER
                    || type.getEntityClass() == null) {
                continue;
            }
            String key = type.getKey().toString();
            Entity entity =
                    server.objects()
                            .entity(
                                    type.isAlive()
                                            ? new FakeWorlds.FakeLiving(game, key, AT)
                                            : new FakeWorlds.FakeEntity(game, key, AT));
            types++;
            for (Class<?> api : interfacesOf(entity.getClass())) {
                for (Method method : api.getMethods()) {
                    read(entity, method, throwing);
                }
            }
        }
        assertThat(types).isGreaterThan(100);
        assertThat(throwing)
                .as("reads a plugin acts on: never invented")
                .contains(
                        "AbstractArrow#getItemStack",
                        "AbstractArrow#getPickupStatus",
                        "Item#getOwner",
                        "Item#getThrower");
        assertThat(throwing).containsExactlyInAnyOrderElementsOf(STILL_THROWING);
    }

    /** As Paper, the delay 32767 means nobody picks it up; an item and a listed block drop. */
    @Test
    void whetherAPlayerMayPickAnItemUpFollowsItsDelay() {
        ErisServer server = (ErisServer) Bukkit.getServer();
        var spawned =
                (org.bukkit.entity.Item)
                        server.objects()
                                .entity(
                                        new FakeItems.FakeItemEntity(
                                                game,
                                                dev.brms.eris.bridge.ItemSnapshot.of(
                                                        "minecraft:stone", 1)));
        var listed =
                new ErisDropItem(
                        server, Bukkit.getWorld("world"), 0, 64, 0, new ItemStack(Material.STONE));
        for (org.bukkit.entity.Item item : java.util.List.of(spawned, listed)) {
            item.setPickupDelay(10);
            assertThat(item.canPlayerPickup()).isTrue();
            item.setPickupDelay(32767);
            assertThat(item.canPlayerPickup()).isFalse();
            item.setPickupDelay(0);
            item.setPickupDelay(Integer.MAX_VALUE);
            assertThat(item.canPlayerPickup()).isFalse();
        }
    }

    /** WorldGuard asks a rocket who set it off; a dispenser's has nobody (the owner answers). */
    @Test
    void aRocketAnswersWhoSetItOff() {
        ErisServer server = (ErisServer) Bukkit.getServer();
        FakeWorlds.FakeEntity rocket =
                new FakeWorlds.FakeEntity(game, "minecraft:firework_rocket", AT);
        var wrapped = (org.bukkit.entity.Firework) server.objects().entity(rocket);
        assertThat(wrapped.getSpawningEntity()).isNull();
        UUID shooter = UUID.randomUUID();
        rocket.shooter = shooter;
        assertThat(wrapped.getSpawningEntity()).isEqualTo(shooter);
    }

    /** EssentialsX charges a creeper it spawned: ignored, not an error. */
    @Test
    void chargingACreeperIsIgnored() {
        ErisServer server = (ErisServer) Bukkit.getServer();
        var creeper =
                (org.bukkit.entity.Creeper)
                        server.objects()
                                .entity(new FakeWorlds.FakeLiving(game, "minecraft:creeper", AT));
        creeper.setPowered(true);
        // A charge is what a stacker merges away: unknown rather than "none".
        assertThatThrownBy(creeper::isPowered).isInstanceOf(UnsupportedOperationException.class);
    }

    private static Set<Class<?>> interfacesOf(Class<?> type) {
        Set<Class<?>> found = new java.util.LinkedHashSet<>();
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            for (Class<?> api : at.getInterfaces()) {
                if (Entity.class.isAssignableFrom(api)) {
                    found.add(api);
                }
            }
        }
        return found;
    }

    private static void read(Entity entity, Method method, Set<String> throwing) {
        String name = method.getName();
        boolean read =
                name.startsWith("get")
                        || name.startsWith("is")
                        || name.startsWith("has")
                        || name.startsWith("can");
        if (!read
                || method.isDefault()
                || method.getReturnType() == void.class
                || Modifier.isStatic(method.getModifiers())) {
            return;
        }
        Object[] args = new Object[method.getParameterCount()];
        for (int i = 0; i < args.length; i++) {
            args[i] = argument(method.getParameterTypes()[i]);
        }
        try {
            method.invoke(entity, args);
        } catch (InvocationTargetException e) {
            // A missing member says so; the fake bridge's own unimplemented defaults are not one.
            if (e.getCause() instanceof UnsupportedOperationException stub
                    && String.valueOf(stub.getMessage()).contains("is not implemented")) {
                throwing.add(method.getDeclaringClass().getSimpleName() + "#" + name);
            }
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static Object argument(Class<?> type) {
        if (type == int.class) {
            // A distance of 0 would mean "without end" to the line of sight reads.
            return 1;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == float.class) {
            return 0F;
        }
        if (type == double.class) {
            return 0D;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == UUID.class) {
            return UUID.randomUUID();
        }
        if (type == Material.class) {
            return Material.STONE;
        }
        if (type == ItemStack.class) {
            return new ItemStack(Material.STONE);
        }
        if (type == EquipmentSlot.class) {
            return EquipmentSlot.HAND;
        }
        return null;
    }
}
