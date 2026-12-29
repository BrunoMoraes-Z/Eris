// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.CommandOwner;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.Tri;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-040: the {@code Player} of a mod machine in the Paper binding, against a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation") // the deprecated members are answered too
class MachinePlayerTest {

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

    private static ErisObjects objects() {
        return ((ErisServer) Bukkit.getServer()).objects();
    }

    private FakeMachine owned(UUID owner, String name) {
        return new FakeMachine(bridge, MachineIdentity.owned("create", owner, name));
    }

    private static void assertNeverEqual(Object machine, Object owner) {
        assertThat(machine.equals(owner)).isFalse();
        assertThat(owner.equals(machine)).isFalse();
    }

    /** The members of {@code Player} that the wrapper of a real player implements itself. */
    private static List<Method> playerMembers() {
        List<Method> members = new ArrayList<>();
        for (Method own : ErisPlayer.class.getDeclaredMethods()) {
            boolean inApi =
                    Arrays.stream(Player.class.getMethods())
                            .anyMatch(api ->
                                    api.getName().equals(own.getName())
                                            && Arrays.equals(
                                                    api.getParameterTypes(),
                                                    own.getParameterTypes()));
            if (inApi && !own.isBridge() && !own.isSynthetic()) {
                members.add(own);
            }
        }
        return members;
    }

    @Test
    void theMachineAnswersEveryMemberAPlayerDoes() {
        for (Method member : playerMembers()) {
            assertThat(
                            Arrays.stream(ErisMachinePlayer.class.getDeclaredMethods())
                                    .anyMatch(own ->
                                            own.getName().equals(member.getName())
                                                    && Arrays.equals(
                                                            own.getParameterTypes(),
                                                            member.getParameterTypes())))
                    .as(member.toString())
                    .isTrue();
        }
    }

    @Test
    void noVoidMemberReachesTheGame() throws Exception {
        FakeMachine machine = owned(UUID.randomUUID(), "Idle");
        Player actor = objects().player(machine.bridge);
        machine.calls.clear();

        for (Method member : playerMembers()) {
            // Metadata is the machine's own store and checks its arguments.
            if (member.getReturnType() != void.class || member.getName().endsWith("Metadata")) {
                continue;
            }
            Object[] arguments =
                    Arrays.stream(member.getParameterTypes())
                            .map(type -> java.lang.reflect.Array.newInstance(type, 1))
                            .map(array -> java.lang.reflect.Array.get(array, 0))
                            .toArray();
            Player.class
                    .getMethod(member.getName(), member.getParameterTypes())
                    .invoke(actor, arguments);
        }

        assertThat(machine.calls).isEmpty();
    }

    @Test
    void changesAreIgnored() {
        var connected = bridge.connect("Target");
        Player owner = Bukkit.getPlayer(connected.uuid());
        FakeMachine machine = owned(connected.uuid(), "Target");
        Player actor = objects().player(machine.bridge);
        connected.messages.clear(); // the fixture plugin greets a player who joins
        Location elsewhere = new Location(Bukkit.getWorld("world"), 100, 70, 100);

        assertThat(actor.teleport(elsewhere)).isFalse();
        assertThat(actor.teleportAsync(elsewhere).join()).isFalse();
        actor.setGameMode(GameMode.CREATIVE);
        actor.kickPlayer("bye");
        actor.setHealth(1);
        actor.setOp(true);
        actor.sendMessage("refused");

        assertThat(machine.state.location().x()).isEqualTo(0.5);
        assertThat(actor.getGameMode()).isEqualTo(GameMode.SURVIVAL);
        assertThat(machine.state.kicked).isNull();
        assertThat(machine.state.messages).isEmpty();
        assertThat(connected.messages).isEmpty();
        assertThat(owner.isOp()).isFalse();
        assertThat(Bukkit.dispatchCommand(actor, "version")).isFalse();
    }

    @Test
    void anAttachmentGrantsNothing() {
        var plugin = Bukkit.getPluginManager().getPlugins()[0];
        Player actor = objects().player(owned(UUID.randomUUID(), "Attached").bridge);

        actor.addAttachment(plugin, "any.node", true);

        assertThat(actor.hasPermission("any.node")).isFalse();
        assertThat(actor.getEffectivePermissions()).isEmpty();
    }

    @Test
    void itemsAreCopiesAndWritesAreIgnored() {
        FakeMachine machine = owned(UUID.randomUUID(), "Stocked");
        machine.state.inventory().set(0, ItemSnapshot.of("minecraft:stone", 5));
        Player actor = objects().player(machine.bridge);

        ItemStack held = actor.getInventory().getItemInMainHand();
        assertThat(held.getType()).isEqualTo(Material.STONE);
        assertThat(held.getAmount()).isEqualTo(5);
        held.setAmount(1);
        actor.getInventory().getItem(0).setAmount(1);
        actor.getInventory().getContents()[0].setAmount(1);
        objects().heldView(machine.bridge, false).setAmount(1);
        actor.getInventory().setItem(0, null);
        actor.getInventory().clear();
        actor.setItemInHand(null);
        ItemStack given = new ItemStack(Material.DIAMOND, 3);

        assertThat(actor.getInventory().addItem(given)).containsEntry(0, given);
        assertThat(actor.getInventory().removeItem(new ItemStack(Material.STONE))).hasSize(1);
        assertThat(actor.getEnderChest().addItem(given)).containsEntry(0, given);
        assertThat(machine.state.inventory().get(0).count()).isEqualTo(5);
        assertThat(machine.state.inventory().get(1).isEmpty()).isTrue();
        Player other = Bukkit.getPlayer(bridge.connect("Peeker").uuid());
        assertThat(other.openInventory(actor.getInventory())).isNull();
    }

    @Test
    void metadataIsItsOwnAndNeverNpc() {
        var plugin = Bukkit.getPluginManager().getPlugins()[0];
        var connected = bridge.connect("Kept");
        Player actor = objects().player(owned(connected.uuid(), "Kept").bridge);

        actor.setMetadata("seen", new FixedMetadataValue(plugin, 1));
        actor.setMetadata("NPC", new FixedMetadataValue(plugin, true));

        assertThat(actor.hasMetadata("seen")).isTrue();
        assertThat(actor.hasMetadata("NPC")).isFalse();
        assertThat(Bukkit.getPlayer(connected.uuid()).hasMetadata("seen")).isFalse();
    }

    @Test
    void anIgnoredChangeIsLoggedOncePerPlugin() {
        Player actor = objects().player(owned(UUID.randomUUID(), "Logged").bridge);
        List<String> lines = new ArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        if (record.getMessage().contains("mod machine")) {
                            lines.add(record.getMessage());
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        java.util.logging.Logger logger = Bukkit.getLogger();
        Level level = logger.getLevel();
        var source = CallerPlugin.source;
        logger.addHandler(handler);
        logger.setLevel(Level.FINE);
        try {
            CallerPlugin.source = () -> "First";
            actor.kickPlayer("once");
            actor.kickPlayer("twice");
            CallerPlugin.source = () -> "Second";
            actor.setGameMode(GameMode.ADVENTURE);
        } finally {
            CallerPlugin.source = source;
            logger.setLevel(level);
            logger.removeHandler(handler);
        }
        assertThat(lines).hasSize(2);
    }

    @Test
    void anOwnedMachineIsNeverItsOnlineOwner() {
        var connected = bridge.connect("Owner");
        Player owner = Bukkit.getPlayer(connected.uuid());
        FakeMachine machine = owned(connected.uuid(), "Owner");

        Player actor = objects().player(machine.bridge);

        assertThat(actor).isNotSameAs(owner);
        assertNeverEqual(actor, owner);
        assertNeverEqual(actor, Bukkit.getOfflinePlayer("Owner"));
        assertThat(actor.equals(actor)).isTrue();
        assertThat(actor.getUniqueId()).isEqualTo(connected.uuid());
        assertThat(actor.getName()).isEqualTo("Owner");
        assertThat(actor.isOnline()).isFalse();
        assertThat(actor.isOp()).isFalse();
        assertThat(actor.hasPermission("any.node")).isFalse();
        assertThat(actor.isPermissionSet("any.node")).isFalse();
        // The owner keeps his own object and his answers.
        assertThat(Bukkit.getPlayer(connected.uuid())).isSameAs(owner);
        assertThat(Bukkit.getOnlinePlayers()).noneMatch(player -> player == actor);
        assertThat(objects().bridgeOf(actor)).isNull();
    }

    @Test
    void theOwnersMetadataIsNotTheMachines() {
        var connected = bridge.connect("Tagged");
        Player owner = Bukkit.getPlayer(connected.uuid());
        var plugin = Bukkit.getPluginManager().getPlugins()[0];
        owner.setMetadata("vip", new FixedMetadataValue(plugin, true));

        Player actor = objects().player(owned(connected.uuid(), "Tagged").bridge);

        assertThat(actor.hasMetadata("vip")).isFalse();
        assertThat(actor.getMetadata("vip")).isEmpty();
        assertThat(owner.hasMetadata("vip")).isTrue();
    }

    @Test
    void everyEntryPointAnswersTheSameMachineObject() {
        FakeMachine machine = owned(UUID.randomUUID(), "Away");

        Player actor = objects().player(machine.bridge);

        assertThat(objects().entity(machine.bridge)).isSameAs(actor);
        assertThat(objects().admit(machine.bridge)).isSameAs(actor);
        assertThat(objects().isWrapped(actor.getUniqueId())).isFalse();
        assertThat(objects().player(owned(actor.getUniqueId(), "Away").bridge)).isNotSameAs(actor);
    }

    @Test
    void aMachineSenderHasTheOperatorListsAnswerAndNothingElse() {
        var connected = bridge.connect("Operator");
        UUID id = connected.uuid();
        FakeMachine machine = owned(id, "Operator");
        Bukkit.getPluginManager()
                .addPermission(new Permission("eris.test.ops", PermissionDefault.OP));
        Bukkit.getPluginManager()
                .addPermission(new Permission("eris.test.others", PermissionDefault.NOT_OP));
        Player actor = objects().player(machine.bridge);
        CommandSender sender = objects().sender(machine.bridge);

        assertThat(sender).isNotSameAs(actor).isNotSameAs(Bukkit.getPlayer(id));
        // A provider's grant is not asked.
        bridge.permissions.mod.put("eris.test.ops", Tri.TRUE);
        assertThat(sender.isOp()).isFalse();
        assertThat(sender.hasPermission("eris.test.ops")).isFalse();
        assertThat(sender.hasPermission("eris.test.others")).isTrue();
        assertThat(sender.hasPermission("eris.test.unregistered")).isFalse();

        bridge.permissions.setOp(id, true);
        bridge.permissions.mod.put("eris.test.ops", Tri.FALSE);
        assertThat(sender.isOp()).isTrue();
        assertThat(sender.hasPermission("eris.test.ops")).isTrue();
        assertThat(sender.hasPermission("eris.test.others")).isFalse();
        assertThat(sender.hasPermission("eris.test.unregistered")).isTrue();
        assertThat(sender.isPermissionSet("eris.test.ops")).isFalse();
        assertThat(actor.isOp()).isFalse();
        assertThat(actor.hasPermission("eris.test.ops")).isFalse();

        bridge.permissions.setOp(id, false);
        bridge.permissions.mod.remove("eris.test.ops");
        assertThat(sender.isOp()).isFalse();
    }

    @Test
    void onlyTheSenderOfAMachinesCommandDispatchesAnother() {
        FakeMachine machine = owned(UUID.randomUUID(), "Dispatcher");
        bridge.permissions.setOp(machine.bridge.uuid(), true);
        Player actor = objects().player(machine.bridge);
        CommandSender sender = objects().sender(machine.bridge);
        bridge.gameCommands.put("erisgamecommand", CommandOwner.VANILLA);
        int before = bridge.dispatched.size();

        // A plugin command of the command map, and a line that falls through to the game.
        assertThat(Bukkit.dispatchCommand(sender, "version")).isTrue();
        Bukkit.dispatchCommand(sender, "erisgamecommand now");
        assertThat(bridge.dispatched).hasSize(before + 1);
        assertThat(bridge.dispatched.get(before)[0]).isSameAs(machine.bridge);
        assertThat(Bukkit.dispatchCommand(actor, "version")).isFalse();
        assertThat(Bukkit.dispatchCommand(actor, "erisgamecommand now")).isFalse();
        assertThat(bridge.dispatched).hasSize(before + 1);
    }

    @Test
    void anOwnerWhoJoinsLaterGetsHisOwnObject() {
        UUID later =
                UUID.nameUUIDFromBytes("Later".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Player actor = objects().player(owned(later, "Later").bridge);

        var connected = bridge.connect("Later");

        assertThat(connected.uuid()).isEqualTo(later);
        Player owner = Bukkit.getPlayer(later);
        assertThat(owner).isNotSameAs(actor);
        assertThat(owner.isOnline()).isTrue();
        assertNeverEqual(actor, owner);
    }

    @Test
    void anActingIdentityIsTheOnlinePlayerHimself() {
        var connected = bridge.connect("Caster");
        Player owner = Bukkit.getPlayer(connected.uuid());
        FakeMachine spell =
                new FakeMachine(
                        bridge, MachineIdentity.acting("ars_nouveau", connected.uuid(), "Caster"));

        assertThat(objects().player(spell.bridge)).isSameAs(owner);
        assertThat(objects().entity(spell.bridge)).isSameAs(owner);
        assertThat(objects().sender(spell.bridge)).isSameAs(owner);
    }

    @Test
    void theCloseOfAnActingMachineDoesNotShowItsOwnersGrid() {
        var connected = bridge.connect("Wizard");
        FakeMachine spell =
                new FakeMachine(
                        bridge, MachineIdentity.acting("ars_nouveau", connected.uuid(), "Wizard"));
        List<InventoryCloseEvent> closes = new ArrayList<>();
        Listener listener = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        InventoryCloseEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> closes.add((InventoryCloseEvent) event),
                        Bukkit.getPluginManager().getPlugin("Hello"));
        try {
            bridge.inventoryHooks.close.fire(
                    new InventoryClose(spell.bridge, java.util.Optional.empty()));
        } finally {
            HandlerList.unregisterAll(listener);
        }

        assertThat(closes).hasSize(1);
        assertThat(closes.get(0).getInventory())
                .isEqualTo(Bukkit.getPlayer(connected.uuid()).getInventory());
    }

    @Test
    void anActingIdentityOfAnAbsentPlayerGetsNoRights() {
        FakeMachine spell =
                new FakeMachine(
                        bridge, MachineIdentity.acting("ars_nouveau", UUID.randomUUID(), "Gone"));

        Player actor = objects().player(spell.bridge);

        assertThat(actor).isInstanceOf(ErisMachinePlayer.class);
        assertThat(actor.hasPermission("any.node")).isFalse();
    }
}
