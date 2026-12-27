// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.LecternTake;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.LecternMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** ADR-062 track V5a: taking the book from a lectern's screen. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class LecternGameTests {

    private static final String BATCH = "eris_lectern";
    private static final BlockPos AT = new BlockPos(1, 2, 1);

    private LecternGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedTakeKeepsTheBook(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        LecternBlockEntity lectern = lectern(helper);
        AbstractContainerMenu menu = lectern.createMenu(1, player.getInventory(), player);
        require(helper, MixinAudit.isApplied("LecternMenuMixin"), "menu mixin");
        require(helper, MixinAudit.isApplied("LecternBlockEntityMixin"), "block entity mixin");
        require(helper, LecternMixinSupport.take() == null, "on without a listener");
        List<LecternTake> seen = new ArrayList<>();
        try (Subscription one =
                hook(
                        helper,
                        e -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            require(helper, !menu.clickMenuButton(player, 3), "took");
            require(helper, lectern.hasBook(), "the book left the lectern");
            require(helper, player.getInventory().isEmpty(), "the player got it");
            require(helper, seen.size() == 1, "events " + seen.size());
            require(helper, seen.get(0).book().typeKey().equals("minecraft:written_book"), "book");
            require(
                    helper,
                    seen.get(0).lectern().pos().y() == helper.absolutePos(AT).getY(),
                    "position");
            // Turning a page and a player who may not build ask nothing.
            menu.clickMenuButton(player, 2);
            player.getAbilities().mayBuild = false;
            require(helper, !menu.clickMenuButton(player, 3), "took without build rights");
            player.getAbilities().mayBuild = true;
            require(helper, seen.size() == 1, "asked " + seen.size());
            // A menu that is not of a block (a mod's own) asks nothing.
            new LecternMenu(2).clickMenuButton(player, 3);
            require(helper, seen.size() == 1, "asked for a menu of no lectern");
        }
        require(helper, LecternMixinSupport.take() == null, "stayed on");
        require(helper, menu.clickMenuButton(player, 3), "not taken without a listener");
        require(helper, !lectern.hasBook(), "still there");
        require(helper, player.getInventory().countItem(Items.WRITTEN_BOOK) == 1, "not given");
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatBreaksTheLecternDoesNotDuplicateTheBook(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        LecternBlockEntity lectern = lectern(helper);
        AbstractContainerMenu menu = lectern.createMenu(1, player.getInventory(), player);
        try (Subscription one =
                hook(helper, e -> helper.getLevel().destroyBlock(helper.absolutePos(AT), false))) {
            require(helper, !menu.clickMenuButton(player, 3), "took from a broken lectern");
        }
        require(helper, player.getInventory().isEmpty(), "a second book");
        finish(helper, player);
    }

    private static Subscription hook(GameTestHelper helper, Consumer<LecternTake> handler) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.hooks().lecternTake().subscribe(handler);
    }

    private static LecternBlockEntity lectern(GameTestHelper helper) {
        helper.setBlock(AT, Blocks.LECTERN.defaultBlockState());
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        LecternBlock.tryPlaceBook(
                null, helper.getLevel(), helper.absolutePos(AT), helper.getBlockState(AT), book);
        return (LecternBlockEntity) helper.getLevel().getBlockEntity(helper.absolutePos(AT));
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-le-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        return player;
    }

    private static void finish(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.setBlock(AT, Blocks.AIR);
        helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(AT)).inflate(4))
                .forEach(ItemEntity::discard);
        helper.succeed();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
