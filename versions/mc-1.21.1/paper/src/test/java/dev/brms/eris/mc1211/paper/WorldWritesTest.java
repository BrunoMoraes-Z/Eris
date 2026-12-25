// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockSide;
import io.papermc.paper.event.world.WorldGameRuleChangeEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.audience.MessageType;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The binding of the world writes, power reads, experience and facade text of ADR-055. */
@SuppressWarnings("deprecation") // the old calls plugins still make
class WorldWritesTest {

    private static final String WORLD = "minecraft:overworld";

    private FakeBridge bridge;
    private FakeWorlds.FakeWorld fake;

    /** One test: a JVM publishes one server, so the class boots one binding. */
    @Test
    void theCallsReachTheBridge(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            fake = bridge.worlds.world(WORLD);
            World world = Bukkit.getWorld("world");
            biomes(world);
            power(world);
            gameRules(world);
            experienceAndText();
        }
    }

    private void biomes(World world) {
        world.setBiome(1, 70, 2, Biome.DESERT);
        world.getBlockAt(3, 4, 5).setBiome(Biome.PLAINS);
        assertThat(fake.biomeWrites)
                .containsExactly("1,70,2=minecraft:desert", "3,4,5=minecraft:plains");

        fake.biomeWrites.clear();
        world.setBiome(1, 2, Biome.DESERT);
        assertThat(fake.biomeWrites).hasSize((world.getMaxHeight() - world.getMinHeight()) / 4);
        assertThat(fake.biomeWrites.get(0))
                .isEqualTo("1," + world.getMinHeight() + ",2=minecraft:desert");

        assertThatThrownBy(() -> world.setBiome(1, 2, 3, Biome.CUSTOM))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> world.setBiome(1, 2, 3, null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(world.refreshChunk(0, 1)).isTrue();
        assertThat(world.refreshChunk(9, 9)).isFalse();
        assertThat(fake.refreshed).containsExactly("0,1", "9,9");
    }

    private void power(World world) {
        Block block = world.getBlockAt(10, 70, 10);
        String own = "10,70,10";
        String east = "11,70,10";

        assertThat(block.isBlockPowered()).isFalse();
        assertThat(block.isBlockIndirectlyPowered()).isFalse();
        assertThat(block.getBlockPower()).isZero();
        fake.directSignals.put(own, 3);
        assertThat(block.isBlockPowered()).isTrue();
        fake.directSignals.clear();

        // A face query asks for the signal of the block's own position in that direction.
        fake.signals.put(own + "/" + BlockSide.EAST, 4);
        assertThat(block.isBlockFacePowered(BlockFace.EAST)).isTrue();
        assertThat(block.isBlockFacePowered(BlockFace.WEST)).isFalse();
        assertThat(block.isBlockFaceIndirectlyPowered(BlockFace.EAST)).isTrue();
        assertThat(block.isBlockFacePowered(BlockFace.SELF)).isFalse();
        assertThat(block.isBlockFaceIndirectlyPowered(BlockFace.NORTH_EAST)).isFalse();
        // No wire on the face, but the face query is true: 15.
        assertThat(block.getBlockPower(BlockFace.EAST)).isEqualTo(15);
        assertThat(block.getBlockPower(BlockFace.WEST)).isZero();
        fake.signals.clear();

        // Wire on the face raises the indirect query even when it gives nothing that way.
        fake.blocks.put(east, "minecraft:redstone_wire[east=none,power=7,west=none]");
        assertThat(block.isBlockFaceIndirectlyPowered(BlockFace.EAST)).isTrue();
        assertThat(block.isBlockFacePowered(BlockFace.EAST)).isFalse();
        assertThat(block.getBlockPower(BlockFace.EAST)).isEqualTo(15);
        // Its power counts once it gives a signal from the neighbour's position.
        fake.signals.put(east + "/" + BlockSide.EAST, 7);
        assertThat(block.getBlockPower(BlockFace.EAST)).isEqualTo(7);
        assertThat(block.getBlockPower()).isEqualTo(7);
        assertThat(block.getBlockPower(BlockFace.NORTH_EAST)).isZero();
        fake.signals.clear();
        fake.blocks.clear();

        // SELF falls back to the block's own neighbour signal.
        fake.neighbourSignals.add(own);
        assertThat(block.isBlockIndirectlyPowered()).isTrue();
        assertThat(block.getBlockPower(BlockFace.SELF)).isEqualTo(15);
        assertThat(block.getBlockPower(BlockFace.NORTH_EAST)).isZero();
        fake.neighbourSignals.clear();
    }

    private void gameRules(World world) {
        List<String> seen = new ArrayList<>();
        Consumer<WorldGameRuleChangeEvent>[] action = newActions();
        action[0] = event -> seen.add(event.getGameRule().getName() + "=" + event.getValue());
        Bukkit.getPluginManager()
                .registerEvent(
                        WorldGameRuleChangeEvent.class,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> action[0].accept((WorldGameRuleChangeEvent) event),
                        Bukkit.getPluginManager().getPlugin("Hello"));

        assertThat(world.setGameRule(GameRule.RANDOM_TICK_SPEED, 9)).isTrue();
        assertThat(world.setGameRuleValue("doDaylightCycle", "false")).isTrue();
        assertThat(seen).containsExactly("randomTickSpeed=9", "doDaylightCycle=false");
        assertThat(fake.ruleWrites).containsExactly("randomTickSpeed=9", "doDaylightCycle=false");

        fake.ruleWrites.clear();
        action[0] = event -> event.setValue("11");
        assertThat(world.setGameRule(GameRule.RANDOM_TICK_SPEED, 2)).isTrue();
        action[0] = event -> event.setCancelled(true);
        assertThat(world.setGameRule(GameRule.RANDOM_TICK_SPEED, 3)).isFalse();
        assertThat(world.setGameRuleValue("randomTickSpeed", "4")).isFalse();
        assertThat(fake.ruleWrites).containsExactly("randomTickSpeed=11");

        // A rule of a mod has no constant for the event and is written without one.
        fake.ruleWrites.clear();
        seen.clear();
        action[0] = event -> seen.add("fired");
        fake.rules.put("modRule", "1");
        assertThat(world.setGameRuleValue("modRule", "2")).isTrue();
        assertThat(world.setGameRuleValue("noSuchRule", "2")).isFalse();
        assertThat(world.setGameRuleValue(null, "2")).isFalse();
        assertThat(seen).isEmpty();
        assertThat(fake.ruleWrites).containsExactly("modRule=2");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Consumer<WorldGameRuleChangeEvent>[] newActions() {
        return new Consumer[1];
    }

    private void experienceAndText() {
        var joined = bridge.connect("Alex");
        org.bukkit.entity.Player player = Bukkit.getPlayer(joined.uuid());

        player.giveExp(10);
        player.giveExp(-4);
        joined.mendingUses = 3;
        player.giveExp(10, true);
        assertThat(joined.experienceCalls)
                .containsExactly("give 10", "give -4", "mend 10", "give 7");
        assertThat(player.applyMending(5)).isEqualTo(2);

        Component text =
                Component.text("hex")
                        .color(TextColor.color(0x12, 0x34, 0x56))
                        .hoverEvent(Component.text("tip"))
                        .clickEvent(ClickEvent.runCommand("/help"));
        String json =
                net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson()
                        .serialize(text);
        assertThat(json).contains("#123456", "hoverEvent", "clickEvent");
        for (CommandSender sender : List.of(player, Bukkit.getConsoleSender())) {
            List<Consumer<CommandSender>> overloads =
                    List.of(
                            to -> to.sendMessage(text),
                            to -> to.sendMessage(Identity.nil(), text),
                            to -> to.sendMessage(() -> Identity.nil(), text),
                            to -> to.sendMessage(text, MessageType.SYSTEM),
                            to -> to.sendMessage(Identity.nil(), text, MessageType.CHAT),
                            to -> to.sendMessage((net.kyori.adventure.text.ComponentLike) text),
                            to ->
                                    to.sendMessage(
                                            text,
                                            net.kyori.adventure.chat.ChatType.CHAT.bind(
                                                    Component.text("name"))));
            var sent = sender == player ? joined.messages : bridge.console.messages;
            for (Consumer<CommandSender> overload : overloads) {
                sent.clear();
                overload.accept(sender);
                assertThat(sent).containsExactly("json:" + json);
            }
        }
    }
}
