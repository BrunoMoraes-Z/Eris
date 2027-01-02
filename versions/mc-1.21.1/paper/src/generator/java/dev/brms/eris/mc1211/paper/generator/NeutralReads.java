// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.generator;

import java.util.Map;
import java.util.TreeMap;

/**
 * What a read member of an entity interface answers when no hand-written class implements it: a
 * listener that meets an exception does not cancel, so a read must not throw (ADR-071, "Reads of
 * entities"). The stub generator writes the expression in place of the {@code
 * UnsupportedOperationException}, for every type that declares the member, new ones included. A
 * value is what Eris knows through another member, or the neutral one: no effect, nothing there, or
 * the game's default. Members absent here still throw; {@code EntityReadsTest} lists them.
 *
 * <p>Keys are {@code Interface#method(ParameterSimpleNames)} of the declaring interface;
 * expressions are the body of a {@code return} in the stub, with parameters {@code p0}, {@code p1}.
 */
final class NeutralReads {

    static final Map<String, String> VALUES = values();

    private NeutralReads() {}

    private static Map<String, String> values() {
        Map<String, String> of = new TreeMap<>();

        // Members every entity, living entity or mob has: only answers that cannot mislead.
        of.put("Entity#getMaxFireTicks()", "1");
        of.put("Entity#getScoreboardEntryName()", "getUniqueId().toString()");
        of.put("Entity#hasFixedPose()", "false");
        of.put("Entity#isFreezeTickingLocked()", "false");
        of.put("Entity#isPersistent()", "true");
        of.put("Entity#isVisibleByDefault()", "true");
        of.put("Entity#isVisualFire()", "false");
        of.put("LivingEntity#getArrowsStuck()", "getArrowsInBody()");
        of.put("LivingEntity#getCollidableExemptions()", "new java.util.HashSet<>()");
        of.put("LivingEntity#getShieldBlockingDelay()", "5");
        of.put("LivingEntity#isCollidable()", "true");
        of.put("Mob#isAware()", "true");
        of.put("Frictional#getFrictionState()", "net.kyori.adventure.util.TriState.NOT_SET");

        // Armour stands: the equipment is real, the rest is a stand as the game makes it.
        of.put("ArmorStand#getHelmet()", "getEquipment().getHelmet()");
        of.put("ArmorStand#getChestplate()", "getEquipment().getChestplate()");
        of.put("ArmorStand#getLeggings()", "getEquipment().getLeggings()");
        of.put("ArmorStand#getBoots()", "getEquipment().getBoots()");
        of.put("ArmorStand#getItemInHand()", "getEquipment().getItemInMainHand()");
        of.put("ArmorStand#getItem(EquipmentSlot)", "getEquipment().getItem(p0)");
        for (String part :
                new String[] {"Body", "Head", "LeftArm", "LeftLeg", "RightArm", "RightLeg"}) {
            of.put("ArmorStand#get" + part + "Pose()", "org.bukkit.util.EulerAngle.ZERO");
            of.put("ArmorStand#get" + part + "Rotations()", "io.papermc.paper.math.Rotations.ZERO");
        }
        of.put("ArmorStand#getDisabledSlots()", "java.util.Set.of()");
        of.put("ArmorStand#hasArms()", "false");
        of.put("ArmorStand#hasBasePlate()", "true");
        of.put("ArmorStand#isVisible()", "true");
        of.put("ArmorStand#isSmall()", "false");
        of.put("ArmorStand#isMarker()", "false");
        of.put("ArmorStand#canMove()", "true");
        of.put("ArmorStand#canTick()", "true");
        of.put("ArmorStand#isSlotDisabled(EquipmentSlot)", "false");
        of.put("ArmorStand#hasEquipmentLock(EquipmentSlot,LockType)", "false");

        // Hanging entities and frames.
        of.put("Attachable#getAttachedFace()", "getFacing().getOppositeFace()");
        of.put("Hanging#getAttachedFace()", "getFacing().getOppositeFace()");
        of.put("ItemFrame#getItemDropChance()", "1.0F");
        of.put("ItemFrame#getRotation()", "org.bukkit.Rotation.NONE");
        of.put("ItemFrame#isFixed()", "false");
        of.put("ItemFrame#isVisible()", "true");
        of.put("Painting#getArt()", "org.bukkit.Art.KEBAB");

        // Arrows and tridents.
        of.put("AbstractArrow#getAttachedBlock()", "null");
        of.put("AbstractArrow#getDamage()", "2.0");
        of.put("AbstractArrow#getKnockbackStrength()", "0");
        of.put("AbstractArrow#getPierceLevel()", "0");
        of.put("AbstractArrow#isCritical()", "false");
        of.put("AbstractArrow#isInBlock()", "false");
        of.put("AbstractArrow#isShotFromCrossbow()", "false");
        of.put("AbstractArrow#getLifetimeTicks()", "0");
        of.put(
                "AbstractArrow#getPickupStatus()",
                "org.bukkit.entity.AbstractArrow.PickupStatus.ALLOWED");
        of.put(
                "AbstractArrow#getHitSound()",
                "getType() == org.bukkit.entity.EntityType.TRIDENT"
                        + " ? org.bukkit.Sound.ITEM_TRIDENT_HIT : org.bukkit.Sound.ENTITY_ARROW_HIT");
        String arrow =
                "new org.bukkit.inventory.ItemStack(getType() =="
                        + " org.bukkit.entity.EntityType.TRIDENT ? org.bukkit.Material.TRIDENT :"
                        + " getType() == org.bukkit.entity.EntityType.SPECTRAL_ARROW ?"
                        + " org.bukkit.Material.SPECTRAL_ARROW : org.bukkit.Material.ARROW)";
        of.put("AbstractArrow#getItemStack()", arrow);
        of.put("AbstractArrow#getItem()", arrow);
        of.put("AbstractArrow#getWeapon()", "null");
        of.put("ThrowableProjectile#getItem()", arrow);
        of.put("SpectralArrow#getGlowingTicks()", "200");
        of.put("Trident#getDamage()", "8.0");
        of.put("Trident#getLoyaltyLevel()", "0");
        of.put("Trident#hasGlint()", "false");
        of.put("Trident#hasDealtDamage()", "false");

        // Falling blocks and dropped items.
        of.put("FallingBlock#canHurtEntities()", "false");
        of.put("FallingBlock#getCancelDrop()", "false");
        of.put("FallingBlock#getDamagePerBlock()", "0.0F");
        of.put("FallingBlock#getMaxDamage()", "40");
        of.put("Item#canMobPickup()", "true");
        of.put("Item#canPlayerPickup()", "true");
        of.put("Item#getHealth()", "5");
        of.put("Item#getOwner()", "null");
        of.put("Item#getThrower()", "null");
        of.put("Item#isUnlimitedLifetime()", "false");

        // Mobs.
        of.put("Creeper#isPowered()", "false");
        of.put("Creeper#isIgnited()", "false");
        of.put("Creeper#getIgniter()", "null");
        of.put("Creeper#getFuseTicks()", "0");
        of.put("Creeper#getMaxFuseTicks()", "30");
        of.put("Creeper#getExplosionRadius()", "3");
        of.put("Enderman#getCarriedBlock()", "null");
        of.put(
                "Enderman#getCarriedMaterial()",
                "new org.bukkit.material.MaterialData(org.bukkit.Material.AIR)");
        of.put("Enderman#isScreaming()", "false");
        of.put("Enderman#hasBeenStaredAt()", "false");
        of.put("Wither#isCharged()", "false");
        of.put("Wither#getBossBar()", "null");
        of.put("Boss#getBossBar()", "null");
        of.put("Wither#getInvulnerabilityTicks()", "0");
        of.put("Wither#getInvulnerableTicks()", "0");
        of.put("Wither#canTravelThroughPortals()", "false");
        of.put("Wither#getTarget(Head)", "null");
        of.put("Snowman#isDerp()", "false");
        of.put("Steerable#getBoostTicks()", "0");
        of.put("Steerable#getCurrentBoostTicks()", "0");
        of.put("Steerable#getSteerMaterial()", "org.bukkit.Material.CARROT_ON_A_STICK");

        // Projectiles and the rest.
        of.put("Firework#getAttachedTo()", "null");
        of.put("Firework#isShotAtAngle()", "false");
        of.put("Firework#isDetonated()", "false");
        of.put("Firework#getTicksFlown()", "getTicksLived()");
        of.put("Firework#getLife()", "getTicksLived()");
        of.put("Firework#getTicksToDetonate()", "0");
        of.put("Firework#getMaxLife()", "0");
        of.put(
                "Firework#getItem()",
                "new org.bukkit.inventory.ItemStack(org.bukkit.Material.FIREWORK_ROCKET)");
        of.put(
                "Firework#getFireworkMeta()",
                "(org.bukkit.inventory.meta.FireworkMeta) new"
                        + " org.bukkit.inventory.ItemStack(org.bukkit.Material.FIREWORK_ROCKET)"
                        + ".getItemMeta()");
        of.put("EnderCrystal#getBeamTarget()", "null");
        of.put("EnderCrystal#isShowingBottom()", "true");
        of.put("AreaEffectCloud#getParticle()", "org.bukkit.Particle.ENTITY_EFFECT");
        of.put("FishHook#getState()", "org.bukkit.entity.FishHook.HookState.UNHOOKED");
        of.put("FishHook#getApplyLure()", "true");
        of.put("FishHook#getBiteChance()", "0.5");
        of.put("FishHook#getMinWaitTime()", "100");
        of.put("FishHook#getMaxWaitTime()", "600");
        of.put("FishHook#getMinLureTime()", "20");
        of.put("FishHook#getMaxLureTime()", "80");
        of.put("FishHook#getMinLureAngle()", "0.0F");
        of.put("FishHook#getMaxLureAngle()", "360.0F");
        of.put("FishHook#getTimeUntilBite()", "0");
        of.put("FishHook#getWaitTime()", "0");
        of.put("FishHook#isRainInfluenced()", "true");
        of.put("FishHook#isSkyInfluenced()", "true");

        // Container carts and chest boats: no loot table is pending that the plugin could read.
        of.put("LootableEntityInventory#canPlayerLoot(UUID)", "true");
        of.put("LootableInventory#canPlayerLoot(UUID)", "true");
        of.put("LootableInventory#getLastFilled()", "-1L");
        of.put("LootableInventory#getLastLooted(UUID)", "null");
        of.put("LootableInventory#getNextRefill()", "-1L");
        of.put("LootableInventory#hasBeenFilled()", "false");
        of.put("LootableInventory#hasPendingRefill()", "false");
        of.put("LootableInventory#hasPlayerLooted(UUID)", "false");
        of.put("LootableInventory#isRefillEnabled()", "false");
        of.put("HopperMinecart#isEnabled()", "true");
        of.put("HopperMinecart#getPickupCooldown()", "0");
        of.put("ExplosiveMinecart#getFuseTicks()", "-1");
        of.put("ExplosiveMinecart#isIgnited()", "false");
        return of;
    }
}
