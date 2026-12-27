// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityFlag;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** A mod's fake player in the bridge: never the player whose UUID it carries (ADR-040, M1b). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MachineGameTests {

    private MachineGameTests() {}

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = new ErisGameBridge(server(helper), System.getLogger("eris-test"));
        // Off in production until M7; these tests are about the machine object.
        bridge.machineActors(true);
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer player(GameTestHelper helper, UUID id) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-m-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        server(helper).getPlayerList().remove(player);
    }

    private static FakePlayer fake(GameTestHelper helper, UUID id, String name) {
        return FakePlayerFactory.get(helper.getLevel(), new GameProfile(id, name));
    }

    private static MachineIdentity identity(PlayerBridge player) {
        return player.machine().orElseThrow();
    }

    /** What a change through a machine must not touch. */
    @SuppressWarnings("deprecation") // Abilities#mayfly has no replacement to read
    private static String state(ServerPlayer player) {
        return player.gameMode.getGameModeForPlayer()
                + " "
                + player.position()
                + " "
                + player.getDeltaMovement()
                + " health="
                + player.getHealth()
                + " food="
                + player.getFoodData().getFoodLevel()
                + " level="
                + player.experienceLevel
                + "/"
                + player.totalExperience
                + " fly="
                + player.getAbilities().mayfly
                + " speed="
                + player.getAbilities().getWalkingSpeed()
                + " slot="
                + player.getInventory().selected
                + " fire="
                + player.getRemainingFireTicks()
                + " name="
                + player.getCustomName()
                + " effects="
                + player.getActiveEffects().size()
                + " data="
                + player.getPersistentData()
                + " items="
                + player.getInventory().save(new net.minecraft.nbt.ListTag())
                + " ender="
                + player.getEnderChestInventory().createTag(player.registryAccess());
    }

    @GameTest(template = "empty")
    public static void aMachineIsNeverItsOnlineOwner(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        ServerPlayer owner = player(helper, id);
        try {
            server(helper).getPlayerList().op(owner.getGameProfile());
            PlayerBridge real = bridge.wrap(owner);
            FakePlayer fake = fake(helper, id, "[AE2]");
            PlayerBridge machine = bridge.wrap(fake);
            require(helper, !(machine instanceof McPlayer), "not a player wrapper");
            require(helper, identity(machine).kind() == MachineIdentity.Kind.OWNED, "owned");
            require(helper, machine.uuid().equals(id), "the owner's UUID, for claims");
            require(
                    helper,
                    machine.name().equals(owner.getGameProfile().getName()),
                    "the owner's name, not the mod's: " + machine.name());
            require(helper, !machine.equals(real) && !real.equals(machine), "not equal");
            require(helper, !machine.hasPermission("minecraft.command.op"), "no permission");
            require(helper, bridge.wrap(fake) == machine, "reused while the identity stays");
            require(helper, bridge.player(id).orElseThrow() == real, "the lookup is the player");
            require(helper, bridge.entity(fake) == machine, "as an attacker or killer");
            require(helper, bridge.ownerPlayer(fake) == machine, "as an owner");
            CommandSenderBridge sender = bridge.sender(fake.createCommandSourceStack());
            require(helper, sender != machine, "a command gets an object of its own");
            require(helper, ((PlayerBridge) sender).machine().isPresent(), "a machine");
            require(helper, sender.name().equals(machine.name()), "the same identity");
            require(
                    helper,
                    bridge.commands().senderOf((EntityBridge) machine) == machine,
                    "as senderOf");
        } finally {
            server(helper).getPlayerList().deop(owner.getGameProfile());
            leave(helper, owner);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aSignClickedByAMachineKeepsItsLevelForWhatItDispatches(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        GameProfile owner = new GameProfile(id, "Signer");
        var players = server(helper).getPlayerList();
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos stone = helper.absolutePos(new BlockPos(1, 4, 1));
        List<CommandSourceStack> sources = new ArrayList<>();
        Consumer<CommandEvent> capture =
                event -> sources.add(event.getParseResults().getContext().getSource());
        NeoForge.EVENT_BUS.addListener(capture);
        try {
            // An operator of level 4: the sign's command has level 2 all the same.
            players.getOps().add(new ServerOpListEntry(owner, 4, false));
            FakePlayer fake = FakePlayerFactory.get(helper.getLevel(), owner);
            helper.getLevel().setBlockAndUpdate(at, Blocks.OAK_SIGN.defaultBlockState());
            SignBlockEntity sign = (SignBlockEntity) helper.getLevel().getBlockEntity(at);
            sign.updateText(
                    text ->
                            text.setMessage(
                                    0,
                                    Component.literal("x")
                                            .withStyle(style ->
                                                    style.withClickEvent(
                                                            new ClickEvent(
                                                                    ClickEvent.Action.RUN_COMMAND,
                                                                    "say signed")))),
                    true);
            sign.executeClickCommandsIfPresent(fake, helper.getLevel(), at, true);
            require(helper, sources.size() == 1, "the sign's command: " + sources.size());
            CommandSourceStack clicked = sources.get(0);

            CommandSenderBridge sender = bridge.sender(clicked);
            CommandSenderBridge again = bridge.sender(clicked);
            require(helper, sender != again, "one object for one command");
            require(helper, sender.hasPermission("any.node"), "the level of an operator");

            sources.clear();
            String line =
                    "setblock "
                            + stone.getX()
                            + " "
                            + stone.getY()
                            + " "
                            + stone.getZ()
                            + " minecraft:stone";
            require(helper, bridge.commands().dispatch(sender, line), "dispatched");
            require(helper, helper.getLevel().getBlockState(stone).is(Blocks.STONE), "it ran");
            CommandSourceStack dispatched = sources.get(0);
            require(helper, dispatched.hasPermission(2), "level 2");
            require(helper, !dispatched.hasPermission(3), "not the operator's level");
            require(helper, dispatched.getEntity() == fake, "the same entity");
            require(helper, dispatched.getLevel() == clicked.getLevel(), "the same world");
            require(
                    helper,
                    dispatched.getPosition().equals(clicked.getPosition()),
                    "the same position");

            require(
                    helper,
                    !bridge.sender(clicked.withPermission(1)).hasPermission("any.node"),
                    "a source of level 1");

            // The object events use: no rights and no command, by no way round.
            PlayerBridge event = bridge.wrap(fake);
            require(helper, !event.hasPermission("any.node"), "the event object holds nothing");
            require(
                    helper,
                    refuses(() -> bridge.commands().dispatch(event, "say no")),
                    "the event object dispatches nothing");
            require(
                    helper,
                    refuses(() -> bridge.commands().proxied(bridge.console(), event)),
                    "nor through a proxy");
        } finally {
            NeoForge.EVENT_BUS.unregister(capture);
            players.deop(owner);
            bridge.close();
        }
        helper.succeed();
    }

    private static boolean refuses(Runnable action) {
        try {
            action.run();
            return false;
        } catch (IllegalArgumentException expected) {
            return true;
        }
    }

    @GameTest(template = "empty")
    public static void primedTntAndProjectilesDoNotNameTheOwner(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        ServerPlayer owner = player(helper, id);
        FakePlayer fake = fake(helper, id, "Deployer");
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 3, 1.5));
        PrimedTnt tnt = new PrimedTnt(helper.getLevel(), at.x, at.y, at.z, fake);
        Arrow arrow = EntityType.ARROW.create(helper.getLevel());
        arrow.setOwner(fake);
        try {
            EntityBridge primer = bridge.entity(tnt).primedBy().orElseThrow();
            require(helper, primer == bridge.wrap(fake), "the machine primed it: " + primer);
            require(helper, bridge.entity(arrow).shooterUuid().isEmpty(), "no shooter by UUID");
        } finally {
            tnt.discard();
            arrow.discard();
            leave(helper, owner);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void noCallOnAMachineChangesItsOwner(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        ServerPlayer owner = player(helper, id);
        owner.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 3));
        try {
            FakePlayer fake = fake(helper, id, "[IF]");
            fake.getInventory().setItem(0, new ItemStack(Items.STICK, 2));
            PlayerBridge machine = bridge.wrap(fake);
            String before = state(owner);
            for (Method method : PlayerBridge.class.getMethods()) {
                if (java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                    continue;
                }
                Class<?>[] types = method.getParameterTypes();
                Object[] arguments = new Object[types.length];
                for (int i = 0; i < types.length; i++) {
                    arguments[i] = argument(types[i], machine);
                }
                try {
                    method.invoke(machine, arguments);
                } catch (InvocationTargetException refused) {
                    // A refused argument is as good as an ignored call.
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
                require(
                        helper,
                        state(owner).equals(before),
                        method.getName() + " changed the owner: " + state(owner));
            }
            machine.inventory().set(0, ItemSnapshot.of("minecraft:stone", 1));
            machine.inventory().clear();
            machine.enderChest().set(0, ItemSnapshot.of("minecraft:stone", 1));
            require(helper, fake.getInventory().getItem(0).is(Items.STICK), "nothing written");
            require(
                    helper,
                    machine.inventory().peek(0).typeKey().equals("minecraft:stick"),
                    "the machine's own items are read");
            require(helper, machine.inventory().nativeHandle() == null, "no game object");
            require(helper, state(owner).equals(before), "the inventories are the machine's");
        } finally {
            leave(helper, owner);
        }
        helper.succeed();
    }

    /** A value that would change something if the call had an effect. */
    private static Object argument(Class<?> type, PlayerBridge machine) {
        if (type == boolean.class) {
            return true;
        }
        if (type == int.class) {
            return 5;
        }
        if (type == long.class) {
            return 5L;
        }
        if (type == float.class) {
            return 0.5f;
        }
        if (type == double.class) {
            return 1.0;
        }
        if (type == String.class) {
            return "minecraft:stone";
        }
        if (type == UUID.class) {
            return UUID.randomUUID();
        }
        if (type == byte[].class) {
            return new CompoundTag().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
        if (type == GameModeKind.class) {
            return GameModeKind.CREATIVE;
        }
        if (type == ItemSnapshot.class) {
            return ItemSnapshot.of("minecraft:stone", 1);
        }
        if (type == LocationRecord.class) {
            return new LocationRecord("minecraft:overworld", 0, 200, 0, 0, 0);
        }
        if (type == PlayerBridge.class || type == EntityBridge.class) {
            return machine;
        }
        return null;
    }

    @GameTest(template = "empty")
    public static void anOwnerWhoJoinsAfterHisMachineGetsHisOwnObject(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        PlayerBridge machine = bridge.wrap(fake(helper, id, "[IF]"));
        require(helper, identity(machine).kind() == MachineIdentity.Kind.SHARED, "unknown UUID");
        require(helper, machine.name().equals("#IF"), "plain name: " + machine.name());
        require(helper, !bridge.hasPlayerWrapper(id), "nothing stored under the UUID");
        ServerPlayer owner = player(helper, id);
        try {
            require(helper, bridge.player(id).orElseThrow() instanceof McPlayer, "a player");
        } finally {
            leave(helper, owner);
        }
        PlayerBridge later = bridge.wrap(fake(helper, id, "[IF]"));
        require(helper, identity(later).kind() == MachineIdentity.Kind.OWNED, "now owned");
        require(helper, later != machine, "a new object for a new identity");
        require(helper, identity(machine).name().equals("#IF"), "the old one is unchanged");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void oneGameObjectWithTwoIdentitiesGivesTwoObjects(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        AtomicReference<UUID> current = new AtomicReference<>(first);
        // Mekanism's form: one fake player whose identity changes per action.
        FakePlayer reused =
                new FakePlayer(
                        helper.getLevel(), new GameProfile(UUID.randomUUID(), "[Mekanism]")) {
                    @Override
                    public UUID getUUID() {
                        UUID owner = current == null ? null : current.get();
                        return owner == null ? super.getUUID() : owner;
                    }
                };
        PlayerBridge one = bridge.wrap(reused);
        current.set(second);
        PlayerBridge two = bridge.wrap(reused);
        require(helper, one.uuid().equals(first), "fixed when made: " + one.uuid());
        require(helper, identity(one).uuid().equals(first), "fixed identity");
        require(helper, two.uuid().equals(second), "the identity of now");
        require(helper, one != two && !one.equals(two), "two objects");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void namesThatPluginsWouldMisreadAreReplaced(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        PlayerBridge empty = bridge.wrap(fake(helper, UUID.randomUUID(), ""));
        require(helper, empty.name().equals("#machine"), "empty name: " + empty.name());
        PlayerBridge neoForge = bridge.wrap(FakePlayerFactory.getMinecraft(helper.getLevel()));
        require(
                helper,
                neoForge.uuid().equals(MachineIdentity.NEOFORGE_PLUGIN_UUID),
                "[Minecraft] is shown under another UUID: " + neoForge.uuid());
        require(helper, neoForge.name().equals("#Minecraft"), "name: " + neoForge.name());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void entityWritesLeaveTheMachineAloneAndItIsNobodysKiller(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Cow cow = null;
        try {
            FakePlayer fake =
                    FakePlayerFactory.get(
                            helper.getLevel(), new GameProfile(UUID.randomUUID(), "[IF]"));
            var machine = (LivingEntityBridge) bridge.wrap((ServerPlayer) fake);
            var attribute = machine.attribute("minecraft:generic.max_health").orElseThrow();
            double health = fake.getAttributeBaseValue(Attributes.MAX_HEALTH);
            float absorption = fake.getAbsorptionAmount();
            boolean silent = fake.isSilent();
            int age = fake.tickCount;

            machine.setAbsorption(3);
            machine.addScoreboardTag("eris-machine");
            machine.setFlag(EntityFlag.SILENT, !silent);
            machine.setTicksLived(age + 100);
            machine.setNoDamageTicks(123);
            attribute.setBaseValue(health + 10);

            require(helper, fake.getAbsorptionAmount() == absorption, "absorption");
            require(helper, !fake.getTags().contains("eris-machine"), "scoreboard tag");
            require(helper, fake.isSilent() == silent, "silent");
            require(helper, fake.tickCount == age, "age");
            require(helper, fake.invulnerableTime != 123, "damage ticks");
            require(
                    helper,
                    fake.getAttributeBaseValue(Attributes.MAX_HEALTH) == health,
                    "attribute");

            cow = helper.spawn(EntityType.COW, new BlockPos(1, 2, 1));
            cow.setLastHurtByPlayer(fake);
            var victim = (LivingEntityBridge) bridge.entity(cow);
            require(helper, victim.killer().isEmpty(), "no killer");
        } finally {
            if (cow != null) {
                cow.discard();
            }
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void untilMachinesAreAskedEventsSeeAFakePlayerAsAnyPlayer(GameTestHelper helper) {
        ErisGameBridge bridge = new ErisGameBridge(server(helper), System.getLogger("eris-test"));
        Cow cow = null;
        try {
            UUID id = UUID.randomUUID();
            FakePlayer fake = FakePlayerFactory.get(helper.getLevel(), new GameProfile(id, "[IF]"));
            var wrapper = bridge.entity(fake);
            require(helper, wrapper instanceof McPlayer, "the player's wrapper");
            require(helper, wrapper.uuid().equals(id), "the game's UUID");
            require(helper, ((PlayerBridge) wrapper).machine().isEmpty(), "no machine");
            require(helper, bridge.ownerPlayer(fake) == wrapper, "the same as an owner");
            boolean silent = fake.isSilent();
            wrapper.setFlag(EntityFlag.SILENT, !silent);
            require(helper, fake.isSilent() != silent, "a write reaches the game object");
            fake.setSilent(silent);

            cow = helper.spawn(EntityType.COW, new BlockPos(1, 2, 1));
            cow.setLastHurtByPlayer(fake);
            var victim = (LivingEntityBridge) bridge.entity(cow);
            require(helper, victim.killer().orElseThrow().uuid().equals(id), "the killer");
            Arrow arrow = helper.spawn(EntityType.ARROW, new BlockPos(1, 3, 1));
            arrow.setOwner(fake);
            require(
                    helper,
                    bridge.entity(arrow).shooterUuid().orElseThrow().equals(id),
                    "the shooter");
            arrow.discard();
            // The sender of its commands is the same wrapper: a plugin sees no other player.
            var sender = bridge.sender(fake.createCommandSourceStack());
            require(helper, sender == wrapper, "the command sender");
            bridge.machineActors(true);
            var machine = bridge.sender(fake.createCommandSourceStack());
            require(helper, ((PlayerBridge) machine).machine().isPresent(), "switched on");
        } finally {
            if (cow != null) {
                cow.discard();
            }
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theSenderOfAnOfflineOperatorsMachineFollowsTheOperatorList(
            GameTestHelper helper) {
        ErisGameBridge bridge = new ErisGameBridge(server(helper), System.getLogger("eris-test"));
        var players = server(helper).getPlayerList();
        GameProfile owner = new GameProfile(UUID.randomUUID(), "Offline");
        try {
            FakePlayer fake = FakePlayerFactory.get(helper.getLevel(), owner);
            players.getOps().add(new ServerOpListEntry(owner, 2, false));
            var sender = (PlayerBridge) bridge.sender(fake.createCommandSourceStack());
            require(helper, sender.uuid().equals(owner.getId()), "the owner's UUID, as before");
            require(helper, bridge.permissions().isOp(sender.uuid()), "an operator's machine");
            players.deop(owner);
            require(helper, !bridge.permissions().isOp(sender.uuid()), "de-opped");
        } finally {
            players.deop(owner);
            bridge.close();
        }
        helper.succeed();
    }
}
