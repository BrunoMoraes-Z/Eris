// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.EntityDamage;
import dev.brms.eris.bridge.EntityInteract;
import dev.brms.eris.bridge.ExplosionBlocks;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PistonMove;
import dev.brms.eris.bridge.PlayerInteract;
import dev.brms.eris.bridge.SignEdit;
import dev.brms.eris.bridge.Vec3d;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The M4 gameplay events and the Sign and Chest states against a fake bridge: each Bukkit event is
 * built the way Paper builds it, a plugin's cancel and edits reach the bridge payload, and
 * unlistened events cost nothing.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GameplayTest {

    private static final String WORLD = "minecraft:overworld";

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin plugin;
    private final List<Event> seen = new ArrayList<>();
    private final Listener listener = new Listener() {};
    private boolean cancel;
    private String interactOnArrival;
    private boolean cancelSign;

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
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
        for (Class<? extends Event> type :
                List.of(
                        PlayerInteractEvent.class,
                        PlayerInteractEntityEvent.class,
                        PlayerInteractAtEntityEvent.class,
                        EntityDamageEvent.class,
                        EntityExplodeEvent.class,
                        BlockExplodeEvent.class,
                        BlockPistonExtendEvent.class,
                        BlockPistonRetractEvent.class,
                        SignChangeEvent.class)) {
            Bukkit.getPluginManager()
                    .registerEvent(
                            type,
                            listener,
                            EventPriority.NORMAL,
                            (l, event) -> {
                                seen.add(event);
                                if (event instanceof PlayerInteractEvent click) {
                                    interactOnArrival =
                                            click.useInteractedBlock()
                                                    + "/"
                                                    + click.useItemInHand();
                                }
                                if (event instanceof SignChangeEvent sign) {
                                    sign.setCancelled(cancelSign);
                                    if (!cancelSign) {
                                        sign.line(0, Component.text("[Shop]"));
                                    }
                                } else if (event instanceof org.bukkit.event.Cancellable c) {
                                    c.setCancelled(cancel);
                                }
                            },
                            plugin);
        }
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private FakeBridge.FakePlayer player() {
        return bridge.online.stream()
                .filter(p -> p.name().equals("Gamer"))
                .findFirst()
                .orElseGet(() -> bridge.connect("Gamer"));
    }

    private ItemSnapshot stone() {
        return ItemSnapshot.of("minecraft:stone", 3);
    }

    @Test
    void theStackOfAnInteractionIsTheStackInTheHand() {
        FakeBridge.FakePlayer player = player();
        cancel = false;
        for (boolean offHand : new boolean[] {false, true}) {
            int slot = offHand ? 40 : player.heldSlot();
            player.inventory().set(slot, stone());
            seen.clear();
            bridge.blocks.interactHook.fire(air(player, offHand, false));

            ((PlayerInteractEvent) seen.get(0)).getItem().setAmount(2);

            assertThat(player.inventory().get(slot).count()).isEqualTo(2);
            player.inventory().set(slot, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        }
    }

    @Test
    void aVetoedInteractionHandsOutACopy() {
        FakeBridge.FakePlayer player = player();
        player.inventory().set(player.heldSlot(), stone());
        cancel = false;
        seen.clear();
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerInteractEvent.class,
                        new org.bukkit.event.Listener() {},
                        EventPriority.MONITOR,
                        (l, event) -> {
                            PlayerInteractEvent click = (PlayerInteractEvent) event;
                            if (click.useItemInHand() == org.bukkit.event.Event.Result.DENY) {
                                click.getItem().setAmount(1);
                            }
                        },
                        plugin);
        PlayerInteract vetoed = air(player, false, true);
        vetoed.useItemResult(dev.brms.eris.bridge.Tri.FALSE);
        bridge.blocks.interactHook.fire(vetoed);

        assertThat(player.inventory().get(player.heldSlot()).count()).isEqualTo(3);
        player.inventory().set(player.heldSlot(), ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
    }

    private PlayerInteract air(FakeBridge.FakePlayer player, boolean offHand, boolean vetoed) {
        return new PlayerInteract(
                player,
                PlayerInteract.Kind.RIGHT_CLICK_AIR,
                WORLD,
                Optional.empty(),
                Optional.empty(),
                offHand,
                stone(),
                vetoed);
    }

    @Test
    void interactBuildsPaperSEventAndMapsTheTwoOutcomes() {
        FakeBridge.FakePlayer player = player();
        player.inventory().set(player.heldSlot(), stone());
        seen.clear();
        cancel = true;
        PlayerInteract denied =
                new PlayerInteract(
                        player,
                        PlayerInteract.Kind.RIGHT_CLICK_BLOCK,
                        WORLD,
                        Optional.of(new BlockCoord(1, 62, 1)),
                        Optional.of(BlockSide.NORTH),
                        false,
                        stone());
        bridge.blocks.interactHook.fire(denied);

        PlayerInteractEvent event = (PlayerInteractEvent) seen.get(0);
        assertThat(event.getAction()).isEqualTo(Action.RIGHT_CLICK_BLOCK);
        assertThat(event.getClickedBlock().getY()).isEqualTo(62);
        assertThat(event.getBlockFace()).isEqualTo(org.bukkit.block.BlockFace.NORTH);
        assertThat(event.getItem().getType()).isEqualTo(Material.STONE);
        assertThat(event.getHand()).isEqualTo(org.bukkit.inventory.EquipmentSlot.HAND);
        assertThat(denied.useBlock()).as("a cancel denies the block").isFalse();
        assertThat(denied.useItem()).as("and the item").isFalse();

        cancel = false;
        PlayerInteract allowed =
                new PlayerInteract(
                        player,
                        PlayerInteract.Kind.RIGHT_CLICK_AIR,
                        WORLD,
                        Optional.empty(),
                        Optional.empty(),
                        true,
                        ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        bridge.blocks.interactHook.fire(allowed);
        PlayerInteractEvent air = (PlayerInteractEvent) seen.get(1);
        assertThat(air.getAction()).isEqualTo(Action.RIGHT_CLICK_AIR);
        assertThat(air.getClickedBlock()).isNull();
        assertThat(air.getItem()).as("an empty hand is null, as in Paper").isNull();
        assertThat(air.getHand()).isEqualTo(org.bukkit.inventory.EquipmentSlot.OFF_HAND);
        assertThat(allowed.useItem()).isTrue();
    }

    @Test
    void interactMapsTheTriStateBothWaysAndKeepsBukkitDefaults() {
        FakeBridge.FakePlayer player = player();
        cancel = false;
        // No answer yet: Bukkit's own defaults (ALLOW for a clicked block, DEFAULT for the item).
        seen.clear();
        PlayerInteract fresh =
                new PlayerInteract(
                        player,
                        PlayerInteract.Kind.RIGHT_CLICK_BLOCK,
                        WORLD,
                        Optional.of(new BlockCoord(1, 62, 1)),
                        Optional.of(BlockSide.NORTH),
                        false,
                        stone());
        bridge.blocks.interactHook.fire(fresh);
        assertThat(interactOnArrival).isEqualTo("ALLOW/DEFAULT");
        assertThat(fresh.useBlockResult()).isEqualTo(dev.brms.eris.bridge.Tri.TRUE);
        assertThat(fresh.useItemResult()).isEqualTo(dev.brms.eris.bridge.Tri.UNDEFINED);

        // A mod's earlier answers are shown to the plugins as DENY and ALLOW.
        seen.clear();
        PlayerInteract seeded =
                new PlayerInteract(
                        player,
                        PlayerInteract.Kind.RIGHT_CLICK_BLOCK,
                        WORLD,
                        Optional.of(new BlockCoord(1, 62, 1)),
                        Optional.of(BlockSide.NORTH),
                        false,
                        stone());
        seeded.useBlockResult(dev.brms.eris.bridge.Tri.FALSE);
        seeded.useItemResult(dev.brms.eris.bridge.Tri.TRUE);
        bridge.blocks.interactHook.fire(seeded);
        assertThat(interactOnArrival).isEqualTo("DENY/ALLOW");
        // The test listener then un-cancels (Bukkit turns a DENY back into DEFAULT).
        assertThat(seeded.useBlockResult()).isEqualTo(dev.brms.eris.bridge.Tri.UNDEFINED);
        assertThat(seeded.useItemResult()).isEqualTo(dev.brms.eris.bridge.Tri.TRUE);
    }

    /** A plugin command under {@code /execute as <mob>} checks the mob's permission. */
    @Test
    void anEntityAnswersPermissionChecksAsAnUnprivilegedSender() {
        var fake =
                new FakeWorlds.FakeLiving(
                        bridge,
                        "minecraft:zombie",
                        new dev.brms.eris.bridge.LocationRecord(WORLD, 1, 65, 1, 0, 0));
        org.bukkit.entity.Entity zombie =
                ((ErisServer) org.bukkit.Bukkit.getServer()).objects().entity(fake);
        org.bukkit.Bukkit.getPluginManager()
                .addPermission(
                        new org.bukkit.permissions.Permission(
                                "eris.test.everyone",
                                org.bukkit.permissions.PermissionDefault.TRUE));

        assertThat(zombie.hasPermission("eris.test.everyone")).isTrue();
        assertThat(zombie.hasPermission("eris.test.nobody")).isFalse();
        zombie.setOp(true);
        assertThat(zombie.isOp()).isFalse();
    }

    @Test
    void interactEntityAndAtEntityAreSeparateEventsWithTheirOwnHandlerList() {
        FakeBridge.FakePlayer player = player();
        var zombie =
                new FakeWorlds.FakeLiving(
                        bridge,
                        "minecraft:zombie",
                        new dev.brms.eris.bridge.LocationRecord(WORLD, 1, 65, 1, 0, 0));
        seen.clear();
        cancel = true;
        EntityInteract plain = new EntityInteract(player, zombie, false, Optional.empty(), stone());
        bridge.blocks.interactEntityHook.fire(plain);
        EntityInteract at =
                new EntityInteract(player, zombie, true, Optional.of(new Vec3d(0, 1, 0)), stone());
        bridge.blocks.interactEntityHook.fire(at);
        cancel = false;

        assertThat(seen.get(0)).isInstanceOf(PlayerInteractEntityEvent.class);
        assertThat(seen.get(0)).isNotInstanceOf(PlayerInteractAtEntityEvent.class);
        assertThat(seen.get(1)).isInstanceOf(PlayerInteractAtEntityEvent.class);
        assertThat(((PlayerInteractAtEntityEvent) seen.get(1)).getClickedPosition().getY())
                .isEqualTo(1.0);
        assertThat(plain.cancelled()).isTrue();
        assertThat(at.cancelled()).isTrue();
    }

    @Test
    void damageSelectsTheEntityEventAndCauseAndWritesTheAmountBack() {
        FakeBridge.FakePlayer player = player();
        var zombie =
                new FakeWorlds.FakeLiving(
                        bridge,
                        "minecraft:zombie",
                        new dev.brms.eris.bridge.LocationRecord(WORLD, 1, 65, 1, 0, 0));
        seen.clear();
        EntityDamage byPlayer =
                new EntityDamage(
                        zombie,
                        "minecraft:player_attack",
                        Optional.of(player),
                        Optional.of(player),
                        6.0);
        bridge.blocks.damageHook.fire(byPlayer);
        EntityDamage fall =
                new EntityDamage(zombie, "minecraft:fall", Optional.empty(), Optional.empty(), 2.0);
        bridge.blocks.damageHook.fire(fall);
        EntityDamage mod =
                new EntityDamage(zombie, "create:saw", Optional.empty(), Optional.empty(), 2.0);
        bridge.blocks.damageHook.fire(mod);

        assertThat(seen.get(0)).isInstanceOf(EntityDamageByEntityEvent.class);
        assertThat(((EntityDamageEvent) seen.get(0)).getCause())
                .isEqualTo(EntityDamageEvent.DamageCause.ENTITY_ATTACK);
        assertThat(seen.get(1)).isNotInstanceOf(EntityDamageByEntityEvent.class);
        assertThat(((EntityDamageEvent) seen.get(1)).getCause())
                .isEqualTo(EntityDamageEvent.DamageCause.FALL);
        assertThat(((EntityDamageEvent) seen.get(2)).getCause())
                .as("a mod's damage type is CUSTOM")
                .isEqualTo(EntityDamageEvent.DamageCause.CUSTOM);
        assertThat(byPlayer.cancelled()).isFalse();
    }

    @Test
    void theEntityOfATntCartExplosionIsAnExplosiveMinecart() {
        var cart =
                new FakeWorlds.FakeEntity(
                        bridge,
                        "minecraft:tnt_minecart",
                        new dev.brms.eris.bridge.LocationRecord(WORLD, 1, 65, 1, 0, 0));
        cart.kind = dev.brms.eris.bridge.EntityKind.MINECART;
        seen.clear();

        bridge.blocks.explosionHook.fire(
                new ExplosionBlocks(
                        WORLD,
                        0,
                        63,
                        0,
                        Optional.of(cart),
                        new ArrayList<>(List.of(new BlockCoord(0, 62, 0))),
                        0.25F));

        assertThat(seen).hasSize(1);
        assertThat(((EntityExplodeEvent) seen.get(0)).getEntity())
                .isInstanceOf(org.bukkit.entity.minecart.ExplosiveMinecart.class);
    }

    @Test
    void anExplosionListIsMutableAndEntityOrBlockSourceSelectsTheEvent() {
        var zombie =
                new FakeWorlds.FakeLiving(
                        bridge,
                        "minecraft:zombie",
                        new dev.brms.eris.bridge.LocationRecord(WORLD, 1, 65, 1, 0, 0));
        seen.clear();
        ExplosionBlocks fromEntity =
                new ExplosionBlocks(
                        WORLD,
                        0,
                        63,
                        0,
                        Optional.of(zombie),
                        new ArrayList<>(
                                List.of(new BlockCoord(0, 62, 0), new BlockCoord(1, 62, 0))),
                        0.25F);
        // A plugin that removes one block: install a one-shot listener through the event itself.
        Bukkit.getPluginManager()
                .registerEvent(
                        EntityExplodeEvent.class,
                        listener,
                        EventPriority.HIGH,
                        (l, event) -> ((EntityExplodeEvent) event).blockList().remove(0),
                        plugin);
        bridge.blocks.explosionHook.fire(fromEntity);

        assertThat(seen.get(0)).isInstanceOf(EntityExplodeEvent.class);
        assertThat(fromEntity.blocks()).containsExactly(new BlockCoord(1, 62, 0));

        ExplosionBlocks fromBlock =
                new ExplosionBlocks(
                        WORLD,
                        0,
                        63,
                        0,
                        Optional.empty(),
                        new ArrayList<>(List.of(new BlockCoord(0, 62, 0))),
                        0.25F);
        cancel = true;
        bridge.blocks.explosionHook.fire(fromBlock);
        cancel = false;
        assertThat(seen.get(1)).isInstanceOf(BlockExplodeEvent.class);
        assertThat(fromBlock.cancelled()).isTrue();
    }

    @Test
    void pistonEventsCarryTheMovedBlocksAndCancel() {
        seen.clear();
        cancel = true;
        PistonMove extend =
                new PistonMove(
                        WORLD,
                        new BlockCoord(0, 63, 0),
                        BlockSide.UP,
                        true,
                        List.of(new BlockCoord(0, 64, 0)));
        bridge.blocks.pistonHook.fire(extend);
        PistonMove retract =
                new PistonMove(WORLD, new BlockCoord(0, 63, 0), BlockSide.UP, false, List.of());
        bridge.blocks.pistonHook.fire(retract);
        cancel = false;

        BlockPistonExtendEvent event = (BlockPistonExtendEvent) seen.get(0);
        assertThat(event.getBlocks()).hasSize(1);
        assertThat(event.getDirection()).isEqualTo(org.bukkit.block.BlockFace.UP);
        assertThat(extend.cancelled()).isTrue();
        assertThat(seen.get(1)).isInstanceOf(BlockPistonRetractEvent.class);
        assertThat(retract.cancelled()).isTrue();
    }

    @Test
    void signChangeLetsAPluginRewriteOrCancelAndColoursSurvive() {
        FakeBridge.FakePlayer player = player();
        seen.clear();
        cancelSign = false;
        SignEdit edit =
                new SignEdit(
                        player,
                        WORLD,
                        new BlockCoord(5, 64, 5),
                        true,
                        List.of("shop", "1", "B 5:S 3", "stone"));
        bridge.blocks.signHook.fire(edit);
        assertThat(((SignChangeEvent) seen.get(0)).getSide()).isEqualTo(Side.FRONT);
        assertThat(edit.cancelled()).isFalse();
        assertThat(edit.linesJson()).isPresent();
        assertThat(edit.linesJson().get().get(0)).contains("[Shop]");
        assertThat(edit.linesJson().get().get(1)).contains("1");

        cancelSign = true;
        SignEdit refused =
                new SignEdit(
                        player, WORLD, new BlockCoord(5, 64, 5), true, List.of("a", "b", "c", "d"));
        bridge.blocks.signHook.fire(refused);
        cancelSign = false;
        assertThat(refused.cancelled()).isTrue();
    }

    @Test
    @SuppressWarnings("deprecation") // the legacy accessors are what plugins call
    void aSignStateReadsAndWritesBothLegacyAndAdventureText() {
        FakeWorlds.FakeWorld world = bridge.worlds.world(WORLD);
        world.blocks.put(
                FakeWorlds.FakeWorld.at(2, 64, 2),
                "minecraft:oak_sign[rotation=0,waterlogged=false]");
        world.putEntityTags(
                FakeWorlds.FakeWorld.at(2, 64, 2),
                new java.util.LinkedHashMap<>(
                        Map.of(
                                "front_text",
                                Map.of(
                                        "messages",
                                        List.of(
                                                "{\"text\":\"[Shop]\",\"color\":\"red\"}",
                                                "{\"text\":\"1\"}",
                                                "{\"text\":\"\"}",
                                                "{\"text\":\"\"}")))));
        Block block = Bukkit.getWorld("world").getBlockAt(2, 64, 2);
        assertThat(block.getType()).isEqualTo(Material.OAK_SIGN);

        Sign sign = (Sign) block.getState();
        assertThat(sign.getLine(0)).isEqualTo("§c[Shop]");
        assertThat(sign.getLines()).hasSize(4);
        assertThat(sign.line(1)).isEqualTo(Component.text("1"));
        sign.setLine(2, "B 5:S 3");
        sign.line(3, Component.text("stone"));
        assertThat(sign.update()).isTrue();

        Object front = world.entityTags(FakeWorlds.FakeWorld.at(2, 64, 2)).get("front_text");
        List<?> messages = (List<?>) ((Map<?, ?>) front).get("messages");
        assertThat((String) messages.get(2)).contains("B 5:S 3");
        assertThat((String) messages.get(3)).contains("stone");
        assertThat(((Sign) block.getState()).getSide(Side.FRONT).getLine(3)).isEqualTo("stone");
        assertThat(sign.getBlock()).isEqualTo(block);
    }

    @Test
    void aChestStateExposesItsInventoryWithTheStateAsHolder() {
        FakeWorlds.FakeWorld world = bridge.worlds.world(WORLD);
        String key = FakeWorlds.FakeWorld.at(3, 64, 3);
        world.blocks.put(key, "minecraft:chest[facing=north,type=single,waterlogged=false]");
        world.containers.put(key, bridge.items.createContainer(27));
        Block block = Bukkit.getWorld("world").getBlockAt(3, 64, 3);

        Chest chest = (Chest) block.getState();
        var inventory = chest.getInventory();
        assertThat(inventory.getSize()).isEqualTo(27);
        assertThat(inventory.getHolder()).isSameAs(chest);
        inventory.setItem(0, new org.bukkit.inventory.ItemStack(Material.DIAMOND, 4));
        assertThat(chest.getBlockInventory().getItem(0).getAmount()).isEqualTo(4);
    }
}
