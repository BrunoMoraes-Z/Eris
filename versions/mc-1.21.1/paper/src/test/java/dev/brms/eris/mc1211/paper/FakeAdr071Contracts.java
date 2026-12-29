// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.HookPoint;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Fakes of the hooks of ADR-071. The hooks live here, one field each. The fakes of the older
 * interfaces extend the abstract classes below and add their older hooks.
 */
final class FakeAdr071Contracts {

    final FakeBridge.FakeHook<dev.brms.eris.bridge.InputToggle> inputToggle =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ArmSwing> inputSwing =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ClientOptionsChange> inputOptions =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ResourcePackStatus> inputPackStatus =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.RecipeBookSettings> inputRecipeBook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.UnknownEntityUse> inputUnknownEntity =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerJump> inputJump =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerFailMove> inputFailMove =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SwapHands> itemsSwapHands =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PickItem> itemsPickItem =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ArmorChange> itemsArmorChange =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ArmorStandManipulate> itemsArmorStand =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ItemFrameChange> itemsFrame =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.FlowerPot> itemsFlowerPot =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.LecternInsert> itemsLecternInsert =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.LecternPage> itemsLecternPage =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BookEdit> itemsEditBook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ItemDamage> itemsItemDamage =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ItemBreak> itemsItemBreak =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ItemCooldown> itemsCooldown =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ShieldDisable> itemsShieldDisable =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.Riptide> itemsRiptide =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ProjectileLaunch> itemsLaunch =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ReadyArrow> itemsReadyArrow =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.CrossbowLoad> itemsLoadCrossbow =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BucketEntity> itemsBucketEntity =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockHarvest> itemsHarvest =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockShear> itemsShearBlock =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityNaming> itemsNameEntity =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityPlacement> itemsPlaceEntity =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ExperiencePickup> experiencePickup =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ExperienceGain> experienceGain =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.LevelChange> experienceLevel =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ExperienceCooldown> experienceCooldown =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ItemMend> experienceMend =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.OrbMerge> experienceOrbMerge =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PreDispense> machinesPreDispense =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.FailedDispense> machinesFailedDispense =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.DispenseArmor> machinesDispenseArmor =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.DispenseLoot> machinesDispenseLoot =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.VaultDisplay> machinesVaultDisplay =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.Compost> machinesCompost =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.CookStart> machinesCookStart =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.CampfireCook> machinesCampfireCook =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.CrafterCraft> machinesCrafter =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PotionEffectChange> combatEffect =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.CloudApply> combatCloudApply =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ExplosionPrime> combatExplosionPrime =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.FireworkExplode> combatFireworkExplode =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.Knockback> combatKnockback =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerVelocity> combatVelocity =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.Resurrect> combatResurrect =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BodyArrows> combatBodyArrows =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityBreed> animalsBreed =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EnterLove> animalsLove =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.FertilizeEgg> animalsFertilize =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityDye> animalsDye =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SheepRegrow> animalsRegrow =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntitySit> animalsSit =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PetDeathMessage> animalsPetDeath =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EnterBlock> animalsEnterBlock =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityToggle> mobsGlide =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityToggle> mobsSwim =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PoseChange> mobsPose =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.HorseJump> mobsHorseJump =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.CreeperIgnite> mobsIgnite =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.MobAnger> mobsAnger =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EndermanStare> mobsStare =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EndermanEscape> mobsEscape =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.HorseTrap> mobsHorseTrap =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SpellCast> mobsSpell =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.MobFlag> mobsFlag = new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PufferPuff> mobsPuff =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ShulkerDuplicate> mobsDuplicate =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.GuardianCurse> mobsGuardianCurse =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SlimeAction> mobsSlime =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SlimeSplit> mobsSplit =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.WitchPotion> mobsWitch =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.TurtleHome> mobsTurtleHome =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.TurtleEggs> mobsTurtleEggs =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PiglinBarter> mobsBarter =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.VillagerTrade> mobsVillagerTrade =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ProfessionChange> mobsProfession =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.DragonPhase> mobsDragonPhase =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.DragonBreath> mobsDragonBreath =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityJump> mobsJump =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityMove> mobsMove =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.InsideBlock> mobsInsideBlock =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.AirChange> mobsAir = new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PreSpawn> mobsPreSpawn =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityPathfind> mobsPath =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerRespawned> playerRespawned =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerTrack> playerTrack =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerUntrack> playerUntrack =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SpawnPointSet> playerSpawnPoint =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerAttack> playerAttack =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.StopUsing> playerStopUsing =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BedFail> playerBedFail =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.DeepSleep> playerDeepSleep =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.Spectate> playerSpectate =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.AttackCooldownReset> playerAttackCooldown =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ConnectionClosed> playerDisconnected =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.RecipeDiscover> playerRecipeDiscover =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SlotChange> playerSlotChange =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.Exhaustion> playerExhaustion =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.StatisticIncrement> playerStatistic =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ChatDecorate> playerChatDecorate =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PlayerCommandList> playerCommandList =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.RecipeBookClick> playerRecipeClick =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.AdvancementGrant> playerAdvancement =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockDamageAbort> blockDamageAbort =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SignOpen> blockSignOpen =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.CauldronChange> blockCauldron =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.MoistureChange> blockMoisture =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.FluidLevelChange> blockFluidLevel =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SpongeAbsorb> blockSponge =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.SculkBloom> blockSculkBloom =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.TntPrime> blockTntPrime =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BellAction> blockBell =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.NotePlay> blockNote =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockCanBuild> blockCanBuild =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BreakProgress> blockBreakProgress =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockPhysics> blockPhysics =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockRedstone> blockRedstone =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockExperience> blockExperience =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockBreakBlock> blockBreakByBlock =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BeaconToggle> blockBeacon =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BeaconEffect> blockBeaconEffect =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.LockCheck> blockLockCheck =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.BlockGameEvent> blockReceiveGameEvent =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityAdded> entityAdded =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityRemovedFromWorld> entityRemoved =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityDiscard> entityDiscarded =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityLeash> entityLeash =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityUnleash> entityUnleash =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.EntityDropItem> entityDropItem =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.TargetHit> projectileTargetHit =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.ExpBottle> projectileExpBottle =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.WaterSplash> projectileWaterSplash =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PortalEnter> portalEnter =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PortalReady> portalReady =
            new FakeBridge.FakeHook<>();
    final FakeBridge.FakeHook<dev.brms.eris.bridge.PortalExit> portalExit =
            new FakeBridge.FakeHook<>();

    /** Every hook above and those of {@code menus}. */
    List<FakeBridge.FakeHook<?>> all(Menus menus) {
        List<FakeBridge.FakeHook<?>> all = new ArrayList<>();
        for (Object holder : List.of(this, menus)) {
            Class<?> type = holder == this ? FakeAdr071Contracts.class : Menus.class;
            for (Field field : type.getDeclaredFields()) {
                if (field.getType() == FakeBridge.FakeHook.class) {
                    try {
                        all.add((FakeBridge.FakeHook<?>) field.get(holder));
                    } catch (IllegalAccessException e) {
                        throw new AssertionError(e);
                    }
                }
            }
        }
        return all;
    }

    dev.brms.eris.bridge.PlayerInputHooks input() {
        return new dev.brms.eris.bridge.PlayerInputHooks() {
            @Override
            public HookPoint<dev.brms.eris.bridge.InputToggle> toggle() {
                return inputToggle;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ArmSwing> swing() {
                return inputSwing;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ClientOptionsChange> options() {
                return inputOptions;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ResourcePackStatus> packStatus() {
                return inputPackStatus;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.RecipeBookSettings> recipeBook() {
                return inputRecipeBook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.UnknownEntityUse> unknownEntity() {
                return inputUnknownEntity;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerJump> jump() {
                return inputJump;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerFailMove> failMove() {
                return inputFailMove;
            }
        };
    }

    dev.brms.eris.bridge.ItemUseHooks items() {
        return new dev.brms.eris.bridge.ItemUseHooks() {
            @Override
            public HookPoint<dev.brms.eris.bridge.SwapHands> swapHands() {
                return itemsSwapHands;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PickItem> pickItem() {
                return itemsPickItem;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ArmorChange> armorChange() {
                return itemsArmorChange;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ArmorStandManipulate> armorStand() {
                return itemsArmorStand;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ItemFrameChange> frame() {
                return itemsFrame;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.FlowerPot> flowerPot() {
                return itemsFlowerPot;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.LecternInsert> lecternInsert() {
                return itemsLecternInsert;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.LecternPage> lecternPage() {
                return itemsLecternPage;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BookEdit> editBook() {
                return itemsEditBook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ItemDamage> itemDamage() {
                return itemsItemDamage;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ItemBreak> itemBreak() {
                return itemsItemBreak;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ItemCooldown> cooldown() {
                return itemsCooldown;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ShieldDisable> shieldDisable() {
                return itemsShieldDisable;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.Riptide> riptide() {
                return itemsRiptide;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ProjectileLaunch> launch() {
                return itemsLaunch;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ReadyArrow> readyArrow() {
                return itemsReadyArrow;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.CrossbowLoad> loadCrossbow() {
                return itemsLoadCrossbow;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BucketEntity> bucketEntity() {
                return itemsBucketEntity;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockHarvest> harvest() {
                return itemsHarvest;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BlockShear> shearBlock() {
                return itemsShearBlock;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityNaming> nameEntity() {
                return itemsNameEntity;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityPlacement> placeEntity() {
                return itemsPlaceEntity;
            }
        };
    }

    dev.brms.eris.bridge.ExperienceHooks experience() {
        return new dev.brms.eris.bridge.ExperienceHooks() {
            @Override
            public HookPoint<dev.brms.eris.bridge.ExperiencePickup> pickup() {
                return experiencePickup;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ExperienceGain> gain() {
                return experienceGain;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.LevelChange> level() {
                return experienceLevel;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ExperienceCooldown> cooldown() {
                return experienceCooldown;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ItemMend> mend() {
                return experienceMend;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.OrbMerge> orbMerge() {
                return experienceOrbMerge;
            }
        };
    }

    dev.brms.eris.bridge.MachineBlockHooks machines() {
        return new dev.brms.eris.bridge.MachineBlockHooks() {
            @Override
            public HookPoint<dev.brms.eris.bridge.PreDispense> preDispense() {
                return machinesPreDispense;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.FailedDispense> failedDispense() {
                return machinesFailedDispense;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.DispenseArmor> dispenseArmor() {
                return machinesDispenseArmor;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.DispenseLoot> dispenseLoot() {
                return machinesDispenseLoot;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.VaultDisplay> vaultDisplay() {
                return machinesVaultDisplay;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.Compost> compost() {
                return machinesCompost;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.CookStart> cookStart() {
                return machinesCookStart;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.CampfireCook> campfireCook() {
                return machinesCampfireCook;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.CrafterCraft> crafter() {
                return machinesCrafter;
            }
        };
    }

    dev.brms.eris.bridge.CombatHooks combat() {
        return new dev.brms.eris.bridge.CombatHooks() {
            @Override
            public HookPoint<dev.brms.eris.bridge.PotionEffectChange> effect() {
                return combatEffect;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.CloudApply> cloudApply() {
                return combatCloudApply;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ExplosionPrime> explosionPrime() {
                return combatExplosionPrime;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.FireworkExplode> fireworkExplode() {
                return combatFireworkExplode;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.Knockback> knockback() {
                return combatKnockback;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PlayerVelocity> velocity() {
                return combatVelocity;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.Resurrect> resurrect() {
                return combatResurrect;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.BodyArrows> bodyArrows() {
                return combatBodyArrows;
            }
        };
    }

    dev.brms.eris.bridge.AnimalHooks animals() {
        return new dev.brms.eris.bridge.AnimalHooks() {
            @Override
            public HookPoint<dev.brms.eris.bridge.EntityBreed> breed() {
                return animalsBreed;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EnterLove> love() {
                return animalsLove;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.FertilizeEgg> fertilize() {
                return animalsFertilize;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityDye> dye() {
                return animalsDye;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.SheepRegrow> regrow() {
                return animalsRegrow;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntitySit> sit() {
                return animalsSit;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PetDeathMessage> petDeath() {
                return animalsPetDeath;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EnterBlock> enterBlock() {
                return animalsEnterBlock;
            }
        };
    }

    dev.brms.eris.bridge.MobHooks mobs() {
        return new dev.brms.eris.bridge.MobHooks() {
            @Override
            public HookPoint<dev.brms.eris.bridge.EntityToggle> glide() {
                return mobsGlide;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityToggle> swim() {
                return mobsSwim;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PoseChange> pose() {
                return mobsPose;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.HorseJump> horseJump() {
                return mobsHorseJump;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.CreeperIgnite> ignite() {
                return mobsIgnite;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.MobAnger> anger() {
                return mobsAnger;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EndermanStare> stare() {
                return mobsStare;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EndermanEscape> escape() {
                return mobsEscape;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.HorseTrap> horseTrap() {
                return mobsHorseTrap;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.SpellCast> spell() {
                return mobsSpell;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.MobFlag> flag() {
                return mobsFlag;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PufferPuff> puff() {
                return mobsPuff;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ShulkerDuplicate> duplicate() {
                return mobsDuplicate;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.GuardianCurse> guardianCurse() {
                return mobsGuardianCurse;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.SlimeAction> slime() {
                return mobsSlime;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.SlimeSplit> split() {
                return mobsSplit;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.WitchPotion> witch() {
                return mobsWitch;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.TurtleHome> turtleHome() {
                return mobsTurtleHome;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.TurtleEggs> turtleEggs() {
                return mobsTurtleEggs;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PiglinBarter> barter() {
                return mobsBarter;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.VillagerTrade> villagerTrade() {
                return mobsVillagerTrade;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.ProfessionChange> profession() {
                return mobsProfession;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.DragonPhase> dragonPhase() {
                return mobsDragonPhase;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.DragonBreath> dragonBreath() {
                return mobsDragonBreath;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityJump> jump() {
                return mobsJump;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityMove> move() {
                return mobsMove;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.InsideBlock> insideBlock() {
                return mobsInsideBlock;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.AirChange> air() {
                return mobsAir;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.PreSpawn> preSpawn() {
                return mobsPreSpawn;
            }

            @Override
            public HookPoint<dev.brms.eris.bridge.EntityPathfind> path() {
                return mobsPath;
            }
        };
    }

    abstract class PlayerBase implements dev.brms.eris.bridge.PlayerHooks {
        @Override
        public HookPoint<dev.brms.eris.bridge.PlayerRespawned> respawned() {
            return playerRespawned;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.PlayerTrack> track() {
            return playerTrack;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.PlayerUntrack> untrack() {
            return playerUntrack;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.SpawnPointSet> spawnPoint() {
            return playerSpawnPoint;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.PlayerAttack> attack() {
            return playerAttack;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.StopUsing> stopUsing() {
            return playerStopUsing;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BedFail> bedFail() {
            return playerBedFail;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.DeepSleep> deepSleep() {
            return playerDeepSleep;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.Spectate> spectate() {
            return playerSpectate;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.AttackCooldownReset> attackCooldown() {
            return playerAttackCooldown;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.ConnectionClosed> disconnected() {
            return playerDisconnected;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.RecipeDiscover> recipeDiscover() {
            return playerRecipeDiscover;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.SlotChange> slotChange() {
            return playerSlotChange;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.Exhaustion> exhaustion() {
            return playerExhaustion;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.StatisticIncrement> statistic() {
            return playerStatistic;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.ChatDecorate> chatDecorate() {
            return playerChatDecorate;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.PlayerCommandList> commandList() {
            return playerCommandList;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.RecipeBookClick> recipeClick() {
            return playerRecipeClick;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.AdvancementGrant> advancement() {
            return playerAdvancement;
        }

        @Override
        public dev.brms.eris.bridge.PlayerInputHooks input() {
            return FakeAdr071Contracts.this.input();
        }

        @Override
        public dev.brms.eris.bridge.ItemUseHooks items() {
            return FakeAdr071Contracts.this.items();
        }

        @Override
        public dev.brms.eris.bridge.ExperienceHooks experience() {
            return FakeAdr071Contracts.this.experience();
        }
    }

    abstract class BlockBase implements dev.brms.eris.bridge.BlockHooks {
        @Override
        public HookPoint<dev.brms.eris.bridge.BlockDamageAbort> damageAbort() {
            return blockDamageAbort;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.SignOpen> signOpen() {
            return blockSignOpen;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.CauldronChange> cauldron() {
            return blockCauldron;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.MoistureChange> moisture() {
            return blockMoisture;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.FluidLevelChange> fluidLevel() {
            return blockFluidLevel;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.SpongeAbsorb> sponge() {
            return blockSponge;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.SculkBloom> sculkBloom() {
            return blockSculkBloom;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.TntPrime> tntPrime() {
            return blockTntPrime;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BellAction> bell() {
            return blockBell;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.NotePlay> note() {
            return blockNote;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BlockCanBuild> canBuild() {
            return blockCanBuild;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BreakProgress> breakProgress() {
            return blockBreakProgress;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BlockPhysics> physics() {
            return blockPhysics;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BlockRedstone> redstone() {
            return blockRedstone;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BlockExperience> experience() {
            return blockExperience;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BlockBreakBlock> breakByBlock() {
            return blockBreakByBlock;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BeaconToggle> beacon() {
            return blockBeacon;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BeaconEffect> beaconEffect() {
            return blockBeaconEffect;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.LockCheck> lockCheck() {
            return blockLockCheck;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BlockGameEvent> receiveGameEvent() {
            return blockReceiveGameEvent;
        }

        @Override
        public dev.brms.eris.bridge.MachineBlockHooks machines() {
            return FakeAdr071Contracts.this.machines();
        }
    }

    abstract class EntityBase implements dev.brms.eris.bridge.EntityHooks {
        @Override
        public HookPoint<dev.brms.eris.bridge.EntityAdded> added() {
            return entityAdded;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.EntityRemovedFromWorld> removed() {
            return entityRemoved;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.EntityDiscard> discarded() {
            return entityDiscarded;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.EntityLeash> leash() {
            return entityLeash;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.EntityUnleash> unleash() {
            return entityUnleash;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.EntityDropItem> dropItem() {
            return entityDropItem;
        }

        @Override
        public dev.brms.eris.bridge.CombatHooks combat() {
            return FakeAdr071Contracts.this.combat();
        }

        @Override
        public dev.brms.eris.bridge.AnimalHooks animals() {
            return FakeAdr071Contracts.this.animals();
        }

        @Override
        public dev.brms.eris.bridge.MobHooks mobs() {
            return FakeAdr071Contracts.this.mobs();
        }
    }

    abstract class ProjectileBase implements dev.brms.eris.bridge.ProjectileHooks {
        @Override
        public HookPoint<dev.brms.eris.bridge.TargetHit> targetHit() {
            return projectileTargetHit;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.ExpBottle> expBottle() {
            return projectileExpBottle;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.WaterSplash> waterSplash() {
            return projectileWaterSplash;
        }
    }

    abstract class PortalBase implements dev.brms.eris.bridge.PortalHooks {
        @Override
        public HookPoint<dev.brms.eris.bridge.PortalEnter> enter() {
            return portalEnter;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.PortalReady> ready() {
            return portalReady;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.PortalExit> exit() {
            return portalExit;
        }
    }

    abstract static class Menus implements dev.brms.eris.bridge.MenuHooks {
        final FakeBridge.FakeHook<dev.brms.eris.bridge.MerchantPurchase> menuTrade =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.AnvilDamage> menuAnvilDamage =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.RecipePick> menuPickRecipe =
                new FakeBridge.FakeHook<>();
        final FakeBridge.FakeHook<dev.brms.eris.bridge.BeaconChoice> menuBeaconChoice =
                new FakeBridge.FakeHook<>();

        @Override
        public HookPoint<dev.brms.eris.bridge.MerchantPurchase> trade() {
            return menuTrade;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.AnvilDamage> anvilDamage() {
            return menuAnvilDamage;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.RecipePick> pickRecipe() {
            return menuPickRecipe;
        }

        @Override
        public HookPoint<dev.brms.eris.bridge.BeaconChoice> beaconChoice() {
            return menuBeaconChoice;
        }
    }
}
