// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A facade class that cannot extend its Eris class forwards abstract methods only, so a default of
 * the API that the Eris class overrides must be forwarded by hand (ADR-055 section 6).
 */
class FacadeDefaultsTest {

    private static final List<String> ENTITIES =
            List.of(
                    "Entity",
                    "LivingEntity",
                    "Player",
                    "Mob",
                    "Creature",
                    "Monster",
                    "Animals",
                    "Tameable",
                    "Ageable",
                    "AgeableMonster",
                    "Pig",
                    "Creeper",
                    "PigZombie",
                    "Projectile",
                    "Hanging",
                    "ItemFrame",
                    "GlowItemFrame",
                    "Painting",
                    "EnderCrystal",
                    "ArmorStand",
                    "SmallFireball",
                    "LargeFireball",
                    "Slime",
                    "MagmaCube",
                    "Turtle",
                    "Witch",
                    "Warden",
                    "Piglin",
                    "EnderDragon",
                    "DragonFireball",
                    "Sheep",
                    "Strider",
                    "Shulker",
                    "ElderGuardian",
                    "Bat",
                    "Evoker",
                    "Illusioner",
                    "AbstractHorse",
                    "SkeletonHorse",
                    "ExperienceOrb",
                    "Villager",
                    "WanderingTrader",
                    "Cod",
                    "Salmon",
                    "TropicalFish",
                    "PufferFish",
                    "Tadpole");

    /** Its default makes the same two writes as the override. */
    private static final String ALLOWED = "Mob#setLootTable(org.bukkit.loot.LootTable, long)";

    @Test
    void everyDefaultAnErisEntityOverridesIsOverriddenByItsCraftClass() throws Exception {
        Set<String> lost = new LinkedHashSet<>();
        for (String name : ENTITIES) {
            lost.addAll(lost(name, "Craft" + name, "Eris" + name));
        }
        lost.addAll(lost("Minecart", "CraftMinecartHopper", "ErisHopperMinecart"));
        lost.addAll(lost("Minecart", "CraftMinecartChest", "ErisStorageMinecart"));
        lost.addAll(lost("Minecart", "CraftMinecartTNT", "ErisExplosiveMinecart"));
        lost.addAll(lost("TNTPrimed", "CraftTNTPrimed", "ErisTntPrimed"));
        lost.addAll(lost("Item", "CraftItem", "ErisItemEntity"));
        lost.addAll(lost("Leash", "CraftLeash", "ErisLeashHitch"));
        assertThat(lost).containsOnly(ALLOWED);
    }

    private static List<String> lost(String label, String craftName, String erisName)
            throws Exception {
        Class<?> craft = Class.forName("org.bukkit.craftbukkit.entity." + craftName);
        Class<?> eris =
                Class.forName(
                        "dev.brms.eris.mc1211.paper." + erisName,
                        false,
                        FacadeDefaultsTest.class.getClassLoader());
        List<String> lost = new ArrayList<>();
        for (Class<?> type = eris; type != Object.class; type = type.getSuperclass()) {
            // The generated stubs are not overrides that answer anything.
            if (type.getPackageName().endsWith(".generated") || type.isAssignableFrom(craft)) {
                continue;
            }
            for (Method method : type.getDeclaredMethods()) {
                int modifiers = method.getModifiers();
                if (method.isBridge()
                        || method.isSynthetic()
                        || Modifier.isStatic(modifiers)
                        || !Modifier.isPublic(modifiers)
                        || !overridesDefault(type, method)) {
                    continue;
                }
                Method used = find(craft, method);
                if (used != null && used.getDeclaringClass().isInterface()) {
                    lost.add(
                            used.getDeclaringClass().getSimpleName()
                                    + "#"
                                    + method.getName()
                                    + Arrays.toString(method.getParameterTypes())
                                            .replace("class ", "")
                                            .replace("interface ", "")
                                            .replace('[', '(')
                                            .replace(']', ')'));
                }
            }
        }
        return lost;
    }

    private static Method find(Class<?> craft, Method method) {
        try {
            return craft.getMethod(method.getName(), method.getParameterTypes());
        } catch (NoSuchMethodException notPartOfTheCraftType) {
            return null;
        }
    }

    private static boolean overridesDefault(Class<?> type, Method method) {
        Set<Class<?>> interfaces = new LinkedHashSet<>();
        collect(type, interfaces);
        for (Class<?> api : interfaces) {
            try {
                if (api.getDeclaredMethod(method.getName(), method.getParameterTypes())
                        .isDefault()) {
                    return true;
                }
            } catch (NoSuchMethodException elsewhere) {
                // not declared by this interface
            }
        }
        return false;
    }

    private static void collect(Class<?> type, Set<Class<?>> interfaces) {
        if (type == null) {
            return;
        }
        for (Class<?> api : type.getInterfaces()) {
            interfaces.add(api);
            collect(api, interfaces);
        }
        collect(type.getSuperclass(), interfaces);
    }
}
