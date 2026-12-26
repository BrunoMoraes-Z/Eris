// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.VehicleDamage;
import dev.brms.eris.bridge.VehicleDestroy;
import dev.brms.eris.bridge.VehicleHooks;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import dev.brms.eris.mc1211.platform.VehicleMixinSupport;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.entity.vehicle.MinecartTNT;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-062 track V2a: the vehicle damage and destroy hooks. A refusal leaves the vehicle, its
 * contents and its riders as they were and drops nothing. Each test subscribes and closes its
 * listeners in the same tick.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class VehicleEventGameTests {

    private static final String BATCH = "eris_vehicle_events";

    private VehicleEventGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void vehicleMixinsApplyAndSwitchOnOnlyForSubscribers(GameTestHelper helper) {
        VehicleEntity boat = (VehicleEntity) add(helper, EntityType.BOAT);
        for (String mixin : List.of("VehicleEntityMixin", "BoatMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        require(helper, VehicleMixinSupport.damage() == null, "damage on without a listener");
        require(helper, VehicleMixinSupport.destroy() == null, "destroy on without a listener");
        try (Subscription one = hooks(helper).damage().subscribe(e -> {})) {
            require(helper, VehicleMixinSupport.damage() != null, "damage off with a listener");
            require(helper, VehicleMixinSupport.destroy() == null, "destroy on for damage");
        }
        try (Subscription one = hooks(helper).destroy().subscribe(e -> {})) {
            require(helper, VehicleMixinSupport.destroy() != null, "destroy off with a listener");
            require(helper, VehicleMixinSupport.damage() == null, "damage on for destroy");
        }
        require(helper, VehicleMixinSupport.damage() == null, "damage stayed on");
        require(helper, VehicleMixinSupport.destroy() == null, "destroy stayed on");
        boat.discard();
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void vehiclesBreakAsTheGameDoesWithoutAListener(GameTestHelper helper) {
        VehicleEntity boat = (VehicleEntity) add(helper, EntityType.BOAT);
        require(helper, boat.hurt(generic(helper), 1), "refused");
        require(helper, boat.getDamage() == 10.0F && !boat.isRemoved(), "" + boat.getDamage());
        boat.hurt(generic(helper), 100);
        require(helper, boat.isRemoved(), "not destroyed");
        require(helper, dropped(helper, Items.OAK_BOAT) == 1, "boat items");
        clear(helper);
        VehicleEntity chest = (VehicleEntity) add(helper, EntityType.CHEST_BOAT);
        fill(chest);
        chest.hurt(generic(helper), 100);
        require(helper, dropped(helper, Items.DIAMOND) == 5, "contents");
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedDamageLeavesTheVehicleUntouched(GameTestHelper helper) {
        for (EntityType<?> type : everyKind()) {
            VehicleEntity vehicle = (VehicleEntity) add(helper, type);
            fill(vehicle);
            try (Seen seen = new Seen(hooks(helper))) {
                seen.onDamage = e -> e.cancelled(true);
                require(helper, !vehicle.hurt(generic(helper), 100), type + ": hurt said yes");
                require(helper, seen.damage.size() == 1, type + ": " + seen.damage.size());
                require(helper, seen.damage.get(0).damage() == 100, type + ": amount");
                require(helper, seen.destroy.isEmpty(), type + ": a destroy after a refusal");
            }
            require(helper, vehicle.getDamage() == 0 && vehicle.getHurtTime() == 0, type + " hit");
            kept(helper, vehicle);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedDestroyKeepsContentsAndRiders(GameTestHelper helper) {
        for (EntityType<?> type : everyKind()) {
            VehicleEntity vehicle = (VehicleEntity) add(helper, type);
            fill(vehicle);
            Entity rider = add(helper, EntityType.PIG);
            boolean rides = rider.startRiding(vehicle, true);
            try (Seen seen = new Seen(hooks(helper))) {
                seen.onDestroy = e -> e.cancelled(true);
                require(helper, vehicle.hurt(generic(helper), 100), type + ": hurt said no");
                require(helper, seen.damage.size() == 1, type + ": damage events");
                require(helper, seen.destroy.size() == 1, type + ": destroy events");
                require(helper, seen.destroy.get(0).attacker().isEmpty(), type + ": attacker");
            }
            require(helper, vehicle.getDamage() == 40.0F, type + ": " + vehicle.getDamage());
            require(helper, !rides || rider.getVehicle() == vehicle, type + ": rider gone");
            rider.stopRiding();
            rider.discard();
            kept(helper, vehicle);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedTntCartDoesNotPrime(GameTestHelper helper) {
        MinecartTNT cart = (MinecartTNT) add(helper, EntityType.TNT_MINECART);
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDestroy = e -> e.cancelled(true);
            cart.hurt(helper.getLevel().damageSources().inFire(), 100);
            require(helper, seen.destroy.size() == 1, "destroy events");
        }
        require(helper, !cart.isRemoved() && cart.getFuse() == -1, "primed: " + cart.getFuse());
        cart.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void attackersAreTheResponsibleEntity(GameTestHelper helper) {
        VehicleEntity boat = (VehicleEntity) add(helper, EntityType.CHEST_BOAT);
        fill(boat);
        Entity shooter = add(helper, EntityType.SKELETON);
        Arrow arrow = (Arrow) add(helper, EntityType.ARROW);
        ServerPlayer player = join(helper, boat.position());
        player.setGameMode(GameType.CREATIVE);
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDestroy = e -> e.cancelled(true);
            boat.hurt(helper.getLevel().damageSources().arrow(arrow, shooter), 1);
            require(helper, attacker(seen.damage.get(0)).equals("minecraft:skeleton"), "arrow");
            require(helper, seen.destroy.isEmpty(), "a destroy for a weak hit");
            // A creative hit removes the vehicle whatever its damage: the other call site.
            require(
                    helper,
                    boat.hurt(helper.getLevel().damageSources().playerAttack(player), 1),
                    "creative");
            require(helper, attacker(seen.damage.get(1)).equals("minecraft:player"), "player");
            require(helper, seen.destroy.size() == 1, "creative destroy events");
            require(
                    helper,
                    seen.destroy
                            .get(0)
                            .attacker()
                            .orElseThrow()
                            .typeKey()
                            .equals("minecraft:player"),
                    "destroy attacker");
        } finally {
            leave(helper, player);
        }
        require(helper, boat.getDamage() == 40.0F, "damage " + boat.getDamage());
        shooter.discard();
        arrow.discard();
        kept(helper, boat);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anExplosionAsksTheSameQuestion(GameTestHelper helper) {
        VehicleEntity cart = (VehicleEntity) add(helper, EntityType.HOPPER_MINECART);
        fill(cart);
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDamage = e -> e.cancelled(true);
            Vec3 at = cart.position().add(0.5, 0, 0);
            helper.getLevel()
                    .explode(null, at.x, at.y, at.z, 2.0F, Level.ExplosionInteraction.NONE);
            require(helper, seen.damage.size() == 1, "events " + seen.damage.size());
            require(helper, seen.damage.get(0).attacker().isEmpty(), "an attacker");
        }
        kept(helper, cart);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedAmountIsTheOneDealtAndOnlyOnce(GameTestHelper helper) {
        VehicleEntity boat = (VehicleEntity) add(helper, EntityType.BOAT);
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDamage = e -> e.damage(0.5);
            boat.hurt(generic(helper), 100);
            require(helper, boat.getDamage() == 5.0F && !boat.isRemoved(), "" + boat.getDamage());
            require(helper, seen.destroy.isEmpty(), "a destroy after a lowered hit");
            seen.onDamage = e -> {};
            boat.hurt(generic(helper), 1);
            require(helper, boat.getDamage() == 15.0F, "an edit leaked: " + boat.getDamage());
            seen.onDamage = e -> e.damage(100);
            boat.hurt(generic(helper), 1);
            require(helper, boat.isRemoved(), "a raised hit did not break it");
        }
        clear(helper);
        helper.succeed();
    }

    /** The game would otherwise drop it, and its contents, a second time. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatRemovesTheVehicleLeavesNothingToDrop(GameTestHelper helper) {
        for (boolean atDamage : new boolean[] {true, false}) {
            VehicleEntity boat = (VehicleEntity) add(helper, EntityType.CHEST_BOAT);
            fill(boat);
            try (Seen seen = new Seen(hooks(helper))) {
                if (atDamage) {
                    seen.onDamage = e -> boat.discard();
                } else {
                    seen.onDestroy = e -> boat.discard();
                }
                boat.hurt(generic(helper), 100);
                require(helper, seen.destroy.size() == (atDamage ? 0 : 1), "destroy events");
            }
            // The discard itself drops the contents, once.
            require(
                    helper,
                    dropped(helper, Items.DIAMOND) == 5,
                    "" + dropped(helper, Items.DIAMOND));
            require(helper, dropped(helper, Items.OAK_CHEST_BOAT) == 0, "the boat item too");
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModsInvulnerabilityFiresNothing(GameTestHelper helper) {
        VehicleEntity boat = (VehicleEntity) add(helper, EntityType.BOAT);
        Consumer<EntityInvulnerabilityCheckEvent> mod =
                event -> {
                    if (event.getEntity() == boat) {
                        event.setInvulnerable(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, mod);
        try (Seen seen = new Seen(hooks(helper))) {
            require(helper, !boat.hurt(generic(helper), 100), "hurt said yes");
            require(helper, seen.damage.isEmpty() && seen.destroy.isEmpty(), "events");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        boat.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFallingBoatAsksBeforeItBreaks(GameTestHelper helper) {
        BlockPos floor = new BlockPos(1, 1, 1);
        helper.setBlock(floor, Blocks.STONE);
        for (boolean refuse : new boolean[] {true, false}) {
            Boat boat = (Boat) add(helper, EntityType.BOAT);
            boat.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(floor.above())));
            boat.setNoGravity(false);
            // The break needs the status a tick on the ground gives.
            boat.tick();
            boat.tick();
            require(helper, boat.getDamage() == 0 && !boat.isRemoved(), "setup");
            Entity rider = add(helper, EntityType.ARMOR_STAND);
            require(helper, rider.startRiding(boat, true), "not riding");
            try (Seen seen = new Seen(hooks(helper))) {
                seen.onDestroy = e -> e.cancelled(refuse);
                boat.fallDistance = 10;
                boat.move(MoverType.SELF, new Vec3(0, -0.5, 0));
                require(helper, seen.destroy.size() == 1, "events " + seen.destroy.size());
                require(helper, seen.destroy.get(0).attacker().isEmpty(), "attacker");
                require(helper, seen.damage.isEmpty(), "a damage event for a fall");
            }
            if (refuse) {
                require(helper, !boat.isRemoved(), "broken although refused");
                require(helper, dropped(helper, Items.OAK_PLANKS) == 0, "dropped planks");
                require(helper, boat.fallDistance == 0, "the fall goes on");
            } else {
                require(helper, boat.isRemoved(), "not broken");
                require(helper, dropped(helper, Items.OAK_PLANKS) == 3, "planks");
            }
            rider.discard();
            boat.discard();
            clear(helper);
        }
        helper.setBlock(floor, Blocks.AIR);
        helper.succeed();
    }

    private static List<EntityType<?>> everyKind() {
        return List.of(
                EntityType.BOAT,
                EntityType.CHEST_BOAT,
                EntityType.MINECART,
                EntityType.CHEST_MINECART,
                EntityType.HOPPER_MINECART,
                TestModEntities.SKIFF,
                TestModEntities.BARGE,
                TestModEntities.WAGON,
                TestModEntities.FREIGHT_WAGON,
                TestModEntities.CARPET);
    }

    /** What the listeners saw, and what they do with it. */
    private static final class Seen implements AutoCloseable {
        final List<VehicleDamage> damage = new ArrayList<>();
        final List<VehicleDestroy> destroy = new ArrayList<>();
        Consumer<VehicleDamage> onDamage = e -> {};
        Consumer<VehicleDestroy> onDestroy = e -> {};
        private final Subscription damaging;
        private final Subscription destroying;

        Seen(VehicleHooks hooks) {
            damaging =
                    hooks.damage()
                            .subscribe(e -> {
                                damage.add(e);
                                onDamage.accept(e);
                            });
            destroying =
                    hooks.destroy()
                            .subscribe(e -> {
                                destroy.add(e);
                                onDestroy.accept(e);
                            });
        }

        @Override
        public void close() {
            damaging.close();
            destroying.close();
        }
    }

    private static String attacker(VehicleDamage damage) {
        return damage.attacker().map(e -> e.typeKey()).orElse("none");
    }

    private static void fill(Entity vehicle) {
        if (vehicle instanceof ContainerEntity container) {
            container.setItem(0, new ItemStack(Items.DIAMOND, 5));
        }
    }

    /** Alive, with what {@link #fill} gave it and nothing on the ground; then removed. */
    private static void kept(GameTestHelper helper, Entity vehicle) {
        require(helper, !vehicle.isRemoved(), vehicle + " is gone");
        List<ItemEntity> items =
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, around(helper));
        require(helper, items.isEmpty(), vehicle + " dropped " + items);
        if (vehicle instanceof ContainerEntity container) {
            require(
                    helper,
                    ((Container) container).countItem(Items.DIAMOND) == 5,
                    vehicle + " lost items");
            container.clearContent();
        }
        vehicle.discard();
    }

    private static net.minecraft.world.damagesource.DamageSource generic(GameTestHelper helper) {
        return helper.getLevel().damageSources().generic();
    }

    private static VehicleHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.entityHooks().vehicles();
    }

    private static ServerPlayer join(GameTestHelper helper, Vec3 at) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-ve-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.getInventory().clearContent();
        player.moveTo(at);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static int dropped(GameTestHelper helper, net.minecraft.world.item.Item item) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, around(helper)).stream()
                .filter(entity -> entity.getItem().is(item))
                .mapToInt(entity -> entity.getItem().getCount())
                .sum();
    }

    private static void clear(GameTestHelper helper) {
        helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, around(helper))
                .forEach(Entity::discard);
    }

    private static AABB around(GameTestHelper helper) {
        return new AABB(helper.absolutePos(new BlockPos(1, 2, 1))).inflate(4);
    }

    private static Entity add(GameTestHelper helper, EntityType<?> type) {
        Entity entity = type.create(helper.getLevel());
        entity.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 4, 1))));
        entity.setNoGravity(true);
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
