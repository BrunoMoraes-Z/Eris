// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * A silent default of a bridge hides a missing implementation: the plugin gets a neutral answer and
 * nothing fails. This names every member the platform still leaves to its default (ADR-072). A
 * piece of work takes the names it implements off the list; a name that is not open any more fails
 * the test too.
 */
class SilentDefaultsTest {

    private record Row(Class<?> bridge, Class<?> platform, Set<String> open) {}

    private static final List<Row> ROWS =
            List.of(
                    new Row(
                            dev.brms.eris.bridge.MinecartBridge.class,
                            McMinecart.class,
                            Set.of(
                                    "hopperEnabled",
                                    "setHopperEnabled",
                                    "fuse",
                                    "setFuse",
                                    "ignite",
                                    "explode")),
                    new Row(
                            dev.brms.eris.bridge.EntityBridge.class,
                            McEntity.class,
                            Set.of(
                                    "arrow",
                                    "trident",
                                    "fallingBlock",
                                    "droppedItem",
                                    "firework",
                                    "primedTnt",
                                    "paintingVariant",
                                    "changePaintingVariant",
                                    "broadcastEvent",
                                    "collidesIn",
                                    "experienceOrb",
                                    "hasVisualFire",
                                    "isInvisible",
                                    "isPersistent",
                                    "isVisibleByDefault",
                                    "pose",
                                    "setInvisible",
                                    "setPersistent",
                                    "setSpawnSource",
                                    "setVisibleByDefault",
                                    "setVisualFire",
                                    "spawnCategory",
                                    "spawnSource",
                                    "trackedBy",
                                    "wetness")),
                    new Row(
                            dev.brms.eris.bridge.LivingEntityBridge.class,
                            McLivingEntity.class,
                            Set.of(
                                    "armorStand",
                                    "enderman",
                                    "creeper",
                                    "neutralMob",
                                    "warden",
                                    "wither",
                                    "zombie",
                                    "bodyYaw",
                                    "breathesUnderWater",
                                    "collisionExemptions",
                                    "createProjectile",
                                    "damageEquipment",
                                    "damageItem",
                                    "finishUsingItem",
                                    "isBlocking",
                                    "isCollidable",
                                    "isJumping",
                                    "itemUse",
                                    "mob",
                                    "playHurtAnimation",
                                    "setBodyYaw",
                                    "setCollidable",
                                    "setCollisionExemptions",
                                    "setItemUseRemaining",
                                    "setJumping",
                                    "startUsingItem",
                                    "stopUsingItem")),
                    new Row(
                            dev.brms.eris.bridge.PlayerBridge.class,
                            McPlayer.class,
                            Set.of(
                                    "attackPeriod",
                                    "attackStrength",
                                    "bed",
                                    "breakBlock",
                                    "canSeeEntity",
                                    "changeRecipes",
                                    "client",
                                    "closeInventory",
                                    "clientBrand",
                                    "clientViewDistance",
                                    "digSpeed",
                                    "dropHeld",
                                    "exhaustion",
                                    "experienceCooldown",
                                    "experienceToNextLevel",
                                    "fishingHook",
                                    "giveLevels",
                                    "healthScale",
                                    "idleMillis",
                                    "isListed",
                                    "isSprinting",
                                    "itemCooldown",
                                    "knownRecipes",
                                    "lastDeathPoint",
                                    "lookAt",
                                    "machine",
                                    "openSign",
                                    "previousGameMode",
                                    "resetAttackStrength",
                                    "resetIdle",
                                    "resourcePackStatus",
                                    "saveData",
                                    "setCanSeeEntity",
                                    "setExperienceCooldown",
                                    "setHealthScale",
                                    "setItemCooldown",
                                    "setLastDeathPoint",
                                    "setListed",
                                    "setSpectated",
                                    "setSprinting",
                                    "sleepAt",
                                    "sleepTicks",
                                    "spectated",
                                    "wakeUp")),
                    new Row(
                            dev.brms.eris.bridge.WorldBridge.class,
                            McWorld.class,
                            Set.of(
                                    "applyBoneMeal",
                                    "autoSave",
                                    "blockDrops",
                                    "blockShape",
                                    "canSurvive",
                                    "clearWeatherTime",
                                    "climate",
                                    "counts",
                                    "createFallingBlock",
                                    "persistentData",
                                    "playersSeeing",
                                    "save",
                                    "setClearWeatherTime",
                                    "setPersistentData",
                                    "setSpawnInterval",
                                    "setSpawnLimit",
                                    "spawnInterval",
                                    "spawnLimit",
                                    "tickBlock")),
                    new Row(
                            dev.brms.eris.bridge.ChunkBridge.class,
                            McChunk.class,
                            Set.of(
                                    "inhabitedTime",
                                    "mayContainBiome",
                                    "mayContainState",
                                    "persistentData",
                                    "setInhabitedTime",
                                    "setPersistentData",
                                    "status")),
                    new Row(
                            dev.brms.eris.bridge.BlockBridge.class,
                            McBlocks.class,
                            Set.of("gameEvents", "isPreferredTool", "stateInfo")),
                    new Row(
                            dev.brms.eris.bridge.ServerInfoBridge.class,
                            McServerInfo.class,
                            Set.of(
                                    "dataPacks",
                                    "kicksUnlisted",
                                    "reloadWhitelist",
                                    "savePlayers",
                                    "setDefaultGameMode",
                                    "setKicksUnlisted",
                                    "setMaxPlayers",
                                    "setMotd",
                                    "setWhitelistEnabled",
                                    "settings",
                                    "stop",
                                    "tickTimes")),
                    new Row(
                            dev.brms.eris.bridge.OfflinePlayerDirectory.class,
                            McOfflinePlayers.class,
                            Set.of("saved", "statistic")),
                    new Row(
                            dev.brms.eris.bridge.ItemBridge.class,
                            McItems.class,
                            Set.of("createItemEntity")),
                    new Row(
                            dev.brms.eris.bridge.CommandBridge.class,
                            BrigadierCommands.class,
                            Set.of("feedbackSender")));

    @Test
    void everyMemberLeftToItsDefaultIsOnTheList() {
        for (Row row : ROWS) {
            Set<String> open = new TreeSet<>();
            for (Method member : row.bridge().getDeclaredMethods()) {
                if (member.isDefault() && !implemented(row.platform(), member)) {
                    open.add(member.getName());
                }
            }
            assertThat(open)
                    .as(row.platform().getSimpleName())
                    .isEqualTo(new TreeSet<>(row.open()));
        }
    }

    private static boolean implemented(Class<?> platform, Method member) {
        for (Class<?> type = platform; type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().equals(member.getName())
                        && Arrays.equals(method.getParameterTypes(), member.getParameterTypes())) {
                    return true;
                }
            }
        }
        return false;
    }
}
