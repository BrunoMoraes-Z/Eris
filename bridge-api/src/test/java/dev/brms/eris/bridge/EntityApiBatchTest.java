// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The contracts of ADR-072: silent defaults, thread rules and values that do not change. */
class EntityApiBatchTest {

    /** Reads that are racy snapshots; every other member of the batch is main thread only. */
    private static final Map<Class<?>, Set<String>> ANY_THREAD =
            Map.of(
                    EntityBridge.class,
                    Set.of(
                            "isInvisible",
                            "isPersistent",
                            "isVisibleByDefault",
                            "spawnSource",
                            "spawnCategory",
                            "pose",
                            "hasVisualFire",
                            "arrow",
                            "trident",
                            "fallingBlock",
                            "droppedItem",
                            "firework",
                            "primedTnt",
                            "paintingVariant"),
                    LivingEntityBridge.class,
                    Set.of(
                            "mob",
                            "itemUse",
                            "isBlocking",
                            "bodyYaw",
                            "isJumping",
                            "isCollidable",
                            "collisionExemptions",
                            "armorStand",
                            "enderman",
                            "creeper",
                            "neutralMob",
                            "warden",
                            "wither",
                            "zombie"),
                    PlayerBridge.class,
                    Set.of(
                            "client",
                            "isSprinting",
                            "attackStrength",
                            "attackPeriod",
                            "exhaustion",
                            "previousGameMode",
                            "lastDeathPoint",
                            "sleepTicks",
                            "bed",
                            "idleMillis",
                            "clientViewDistance",
                            "clientBrand",
                            "canSeeEntity",
                            "isListed",
                            "healthScale",
                            "resourcePackStatus"),
                    WorldBridge.class,
                    Set.of("clearWeatherTime", "spawnLimit", "spawnInterval"),
                    ChunkBridge.class,
                    Set.of(),
                    BlockBridge.class,
                    Set.of("stateInfo", "isPreferredTool"),
                    ServerInfoBridge.class,
                    Set.of("settings", "tickTimes", "kicksUnlisted", "stop"),
                    OfflinePlayerDirectory.class,
                    Set.of("statistic", "saved"),
                    ItemBridge.class,
                    Set.of(),
                    CommandBridge.class,
                    Set.of());

    private static final Map<Class<?>, Set<String>> MAIN_THREAD =
            Map.of(
                    EntityBridge.class,
                    Set.of(
                            "setInvisible",
                            "setPersistent",
                            "setVisibleByDefault",
                            "setSpawnSource",
                            "wetness",
                            "setVisualFire",
                            "collidesIn",
                            "trackedBy",
                            "broadcastEvent",
                            "changePaintingVariant"),
                    LivingEntityBridge.class,
                    Set.of(
                            "startUsingItem",
                            "stopUsingItem",
                            "finishUsingItem",
                            "setItemUseRemaining",
                            "setBodyYaw",
                            "setJumping",
                            "setCollidable",
                            "setCollisionExemptions",
                            "playHurtAnimation",
                            "breathesUnderWater",
                            "damageEquipment",
                            "damageItem",
                            "createProjectile"),
                    PlayerBridge.class,
                    Set.of(
                            "setSprinting",
                            "resetAttackStrength",
                            "itemCooldown",
                            "setItemCooldown",
                            "setLastDeathPoint",
                            "sleepAt",
                            "wakeUp",
                            "fishingHook",
                            "spectated",
                            "setSpectated",
                            "giveLevels",
                            "experienceToNextLevel",
                            "resetIdle",
                            "breakBlock",
                            "digSpeed",
                            "dropHeld",
                            "knownRecipes",
                            "changeRecipes",
                            "openSign",
                            "lookAt",
                            "setCanSeeEntity",
                            "setListed",
                            "setHealthScale",
                            "saveData"),
                    WorldBridge.class,
                    Set.of(
                            "counts",
                            "playersSeeing",
                            "climate",
                            "setClearWeatherTime",
                            "persistentData",
                            "setPersistentData",
                            "createFallingBlock",
                            "blockDrops",
                            "blockShape",
                            "canSurvive",
                            "applyBoneMeal",
                            "tickBlock",
                            "setSpawnLimit",
                            "setSpawnInterval"),
                    ChunkBridge.class,
                    Set.of(
                            "inhabitedTime",
                            "setInhabitedTime",
                            "persistentData",
                            "setPersistentData",
                            "status",
                            "mayContainState",
                            "mayContainBiome"),
                    BlockBridge.class,
                    Set.of(),
                    ServerInfoBridge.class,
                    Set.of(
                            "dataPacks",
                            "setWhitelistEnabled",
                            "setKicksUnlisted",
                            "reloadWhitelist",
                            "setDefaultGameMode",
                            "setMotd",
                            "setMaxPlayers",
                            "savePlayers"),
                    OfflinePlayerDirectory.class,
                    Set.of(),
                    ItemBridge.class,
                    Set.of("createItemEntity"),
                    CommandBridge.class,
                    Set.of("feedbackSender"));

    private static List<Method> members(Class<?> type, Set<String> names) {
        List<Method> found =
                Arrays.stream(type.getDeclaredMethods())
                        .filter(method -> !method.isSynthetic() && names.contains(method.getName()))
                        .toList();
        assertThat(found.stream().map(Method::getName))
                .as(type.getSimpleName())
                .containsExactlyInAnyOrderElementsOf(names);
        return found;
    }

    private static Object argument(Class<?> type) {
        if (type == boolean.class) {
            return false;
        } else if (type == int.class) {
            return 0;
        } else if (type == long.class) {
            return 0L;
        } else if (type == float.class) {
            return 0f;
        } else if (type == double.class) {
            return 0d;
        } else if (type == OptionalDouble.class) {
            return OptionalDouble.empty();
        }
        return null;
    }

    /** A plugin must not meet an exception because a platform does not answer yet. */
    @Test
    void everyMemberHasASilentDefaultThatAnswers() throws Throwable {
        for (Class<?> type : ANY_THREAD.keySet()) {
            List<Method> all = new ArrayList<>(members(type, ANY_THREAD.get(type)));
            all.addAll(members(type, MAIN_THREAD.get(type)));
            Object bare =
                    Proxy.newProxyInstance(
                            type.getClassLoader(),
                            new Class<?>[] {type},
                            (proxy, method, args) -> {
                                throw new AssertionError("calls " + method);
                            });
            for (Method method : all) {
                assertThat(method.isDefault()).as(method.toString()).isTrue();
                Object[] args =
                        Arrays.stream(method.getParameterTypes())
                                .map(EntityApiBatchTest::argument)
                                .toArray();
                Object answer = InvocationHandler.invokeDefault(bare, method, args);
                if (method.getReturnType() != void.class
                        && !method.getName().equals("damageItem")) { // answers its argument
                    assertThat(answer).as(method.toString()).isNotNull();
                }
            }
        }
    }

    @Test
    void racyReadsAreAnyThreadAndEverythingElseIsNot() {
        for (Class<?> type : ANY_THREAD.keySet()) {
            for (Method method : members(type, ANY_THREAD.get(type))) {
                assertThat(method.isAnnotationPresent(AnyThread.class))
                        .as(method.toString())
                        .isTrue();
            }
            for (Method method : members(type, MAIN_THREAD.get(type))) {
                assertThat(method.isAnnotationPresent(MainThread.class))
                        .as(method.toString())
                        .isTrue();
            }
        }
    }

    @Test
    void whatAClientIsSentAndAMobDoesIsMainThread() {
        for (Method method : ClientBridge.class.getDeclaredMethods()) {
            assertThat(method.isAnnotationPresent(MainThread.class)).as(method.getName()).isTrue();
        }
        Set<String> racy = Set.of("isLeftHanded", "isAggressive", "isAware");
        for (Method method : MobBridge.class.getDeclaredMethods()) {
            assertThat(method.isAnnotationPresent(AnyThread.class))
                    .as(method.getName())
                    .isEqualTo(racy.contains(method.getName()));
        }
    }

    /** Amendment A: what a view has to ask a mod, a block or the item codec for. */
    private static final Set<String> ASKS =
            Set.of(
                    "item",
                    "weapon",
                    "shotFromCrossbow",
                    "attachedTo",
                    "igniter",
                    "highestAnger",
                    "anger",
                    "headTarget",
                    "canBreakDoors",
                    "burnsInDay",
                    "teleportRandomly",
                    "teleportTowards");

    private static final List<Class<?>> VIEWS =
            List.of(
                    ArrowBridge.class,
                    TridentBridge.class,
                    FallingBlockBridge.class,
                    ArmorStandBridge.class,
                    EndermanBridge.class,
                    CreeperBridge.class,
                    DroppedItemBridge.class,
                    FireworkBridge.class,
                    PrimedTntBridge.class,
                    NeutralMobBridge.class,
                    WitherBridge.class,
                    ZombieBridge.class);

    @Test
    void theViewsReadFieldsAnywhereAndWriteOnTheMainThread() {
        for (Class<?> view : VIEWS) {
            for (Method method : view.getDeclaredMethods()) {
                boolean main =
                        method.getReturnType() == void.class || ASKS.contains(method.getName());
                assertThat(method.isAnnotationPresent(MainThread.class))
                        .as(view.getSimpleName() + "." + method.getName())
                        .isEqualTo(main);
                // No default: a platform that gives the view answers every member of it.
                assertThat(method.isDefault()).as(method.toString()).isFalse();
            }
        }
        // WardenBridge: the game keeps the anger in plain maps.
        for (Method method : WardenBridge.class.getDeclaredMethods()) {
            assertThat(method.isAnnotationPresent(MainThread.class)).as(method.getName()).isTrue();
        }
    }

    @Test
    void neutralAnswersRestrictNothing() {
        assertThat(ServerSettings.DEFAULTS.resourcePack()).isEmpty();
        assertThat(ServerSettings.DEFAULTS.enabledPacks()).containsExactly("vanilla");
        assertThat(Wetness.DRY).isEqualTo(new Wetness(false, false, false, false));
        assertThat(WorldCounts.NONE).isEqualTo(new WorldCounts(0, 0, 0, 0));
    }

    @Test
    void aPathKeepsItsPointsAndKnowsItsPlace() {
        List<Vec3d> points = new ArrayList<>(List.of(new Vec3d(0, 0, 0), new Vec3d(1, 0, 0)));
        MobPath path = new MobPath(points, 2, true);
        points.clear();
        assertThat(path.points()).hasSize(2);
        assertThatThrownBy(() -> new MobPath(List.of(), 1, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MobPath(List.of(), -1, false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSavedPlayersDataIsACopyBothWays() {
        byte[] data = {1, 2};
        SavedPlayer saved =
                new SavedPlayer(Optional.empty(), Optional.empty(), Optional.empty(), data);
        data[0] = 9;
        saved.persistentData()[1] = 9;
        assertThat(saved.persistentData()).containsExactly(1, 2);
    }

    @Test
    void valuesRefuseNull() {
        assertThatThrownBy(() -> new ResourcePack(null, "", "", Optional.empty(), false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () -> new ResourcePack(new UUID(0, 1), "", null, Optional.empty(), false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new BlockStateInfo(true, false, false, true, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new BlockClimate(null, 0, 0, 0))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DataPackInfo("vanilla", "{}", null, "COMPATIBLE", true, true))
                .isInstanceOf(NullPointerException.class);
    }
}
