// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ExplosionBlocks;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * {@link EntityBridge#primedBy()} (ADR-039 section 5). The default method of the contract answers
 * empty, so these tests are what proves the platform overrides it.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class TntGameTests {

    private static final String BATCH = "eris_tnt";

    // Every listener hears every explosion, so the two tests that explode run alone.
    private static final String FUSE_BATCH = "eris_tnt_fuse";
    private static final String CHAIN_BATCH = "eris_tnt_chain";

    private TntGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        require(helper, bridge != null, "The plugin service has no live bridge");
        return bridge;
    }

    private static ServerPlayer mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-t-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static BlockPos spot(GameTestHelper helper) {
        return helper.absolutePos(new BlockPos(4, 3, 4));
    }

    private static PrimedTnt tnt(GameTestHelper helper, BlockPos at, LivingEntity owner) {
        ServerLevel level = helper.getLevel();
        PrimedTnt tnt = new PrimedTnt(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, owner);
        tnt.setNoGravity(true);
        tnt.setDeltaMovement(0, 0, 0);
        require(helper, level.addFreshEntity(tnt), "TNT not added");
        return tnt;
    }

    /** The TNT is discarded before it explodes: the source must still be there for plugins. */
    @GameTest(template = "empty", batch = FUSE_BATCH, timeoutTicks = 60)
    public static void theSourceIsReadInsideTheExplosionAfterARealFuse(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mock(helper);
        BlockPos at = spot(helper);
        List<Optional<EntityBridge>> seen = new ArrayList<>();
        List<Boolean> removed = new ArrayList<>();
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .explosion()
                        .subscribe((ExplosionBlocks event) -> {
                            event.source()
                                    .ifPresent(source -> {
                                        removed.add(!source.isAlive());
                                        seen.add(source.primedBy());
                                    });
                            event.cancelled(true);
                        });
        tnt(helper, at, player).setFuse(5);
        helper.runAfterDelay(
                15,
                () -> {
                    try {
                        require(helper, seen.size() == 1, "one explosion: " + seen);
                        require(helper, removed.get(0), "the TNT was not yet discarded");
                        require(
                                helper,
                                seen.get(0).isPresent()
                                        && seen.get(0).get().uuid().equals(player.getUUID()),
                                "source: " + seen.get(0));
                    } finally {
                        subscription.close();
                        leave(helper, player);
                    }
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void nobodyAndNotTntBothHaveNoSource(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        PrimedTnt tnt = tnt(helper, spot(helper), null);
        ServerPlayer player = mock(helper);
        try {
            require(helper, bridge.entity(tnt).primedBy().isEmpty(), "TNT without an owner");
            require(helper, bridge.entity(player).primedBy().isEmpty(), "a player is not TNT");
        } finally {
            tnt.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    /** TNT set off by an explosion belongs to whoever was behind that explosion. */
    @GameTest(template = "empty", batch = CHAIN_BATCH, timeoutTicks = 60)
    public static void chainedTntKeepsThePlayer(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mock(helper);
        ServerLevel level = helper.getLevel();
        BlockPos at = spot(helper);
        BlockPos block = at.east();
        level.setBlock(at.below(), Blocks.OBSIDIAN.defaultBlockState(), 3);
        level.setBlock(block, Blocks.TNT.defaultBlockState(), 2);
        BlockCoord only = new BlockCoord(block.getX(), block.getY(), block.getZ());
        Subscription subscription =
                bridge.blocks()
                        .gameplay()
                        .explosion()
                        .subscribe((ExplosionBlocks event) ->
                                event.blocks().removeIf(pos -> !pos.equals(only)));
        tnt(helper, at, player).setFuse(2);
        helper.runAfterDelay(
                6,
                () -> {
                    List<PrimedTnt> chained =
                            level.getEntitiesOfClass(PrimedTnt.class, new AABB(at).inflate(8));
                    try {
                        require(helper, chained.size() == 1, "chained TNT: " + chained);
                        Optional<EntityBridge> source = bridge.entity(chained.get(0)).primedBy();
                        require(
                                helper,
                                source.isPresent() && source.get().uuid().equals(player.getUUID()),
                                "source of the chain: " + source);
                    } finally {
                        chained.forEach(Entity::discard);
                        subscription.close();
                        leave(helper, player);
                    }
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anOwnerWhoLeftIsAnsweredWithoutComingBack(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mock(helper);
        PrimedTnt tnt = tnt(helper, spot(helper), player);
        EntityBridge entity = bridge.entity(tnt);
        leave(helper, player);
        tnt.discard();
        require(helper, !bridge.hasPlayerWrapper(player.getUUID()), "still wrapped after leaving");

        Optional<EntityBridge> source = entity.primedBy();

        require(
                helper,
                source.isPresent()
                        && source.get() instanceof PlayerBridge
                        && source.get().uuid().equals(player.getUUID()),
                "departed source: " + source);
        require(
                helper,
                !bridge.hasPlayerWrapper(player.getUUID()),
                "asking put the departed player back");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRespawnedOwnerIsTheLivePlayer(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mock(helper);
        PrimedTnt tnt = tnt(helper, spot(helper), player);
        EntityBridge entity = bridge.entity(tnt);
        ServerPlayer next =
                helper.getLevel()
                        .getServer()
                        .getPlayerList()
                        .respawn(player, false, Entity.RemovalReason.KILLED);
        try {
            Optional<EntityBridge> source = entity.primedBy();
            require(helper, next != player, "no new player object");
            require(
                    helper,
                    source.isPresent() && source.get().nativeHandle() == next,
                    "not the live player: " + source);
        } finally {
            tnt.discard();
            leave(helper, next);
        }
        helper.succeed();
    }
}
