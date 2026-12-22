// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidInteractionRegistry;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Stand-in for a mod's fluid: a fluid type, its source and flowing fluids, block and bucket, and an
 * interaction with water that turns it into prismarine. GameTest source set only; it never ships.
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModFluids {

    public static FluidType type;
    public static BaseFlowingFluid.Source source;
    public static BaseFlowingFluid.Flowing flowing;
    public static LiquidBlock block;
    public static BucketItem bucket;

    private TestModFluids() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("erismod", path);
    }

    private static BaseFlowingFluid.Properties properties() {
        return new BaseFlowingFluid.Properties(() -> type, () -> source, () -> flowing)
                .block(() -> block)
                .bucket(() -> bucket);
    }

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                NeoForgeRegistries.Keys.FLUID_TYPES,
                helper -> {
                    type =
                            new FluidType(
                                    FluidType.Properties.create()
                                            .sound(
                                                    SoundActions.BUCKET_FILL,
                                                    SoundEvents.BUCKET_FILL));
                    helper.register(id("sludge"), type);
                });
        event.register(
                Registries.FLUID,
                helper -> {
                    create();
                    helper.register(id("sludge"), source);
                    helper.register(id("flowing_sludge"), flowing);
                });
        event.register(
                Registries.BLOCK,
                helper -> {
                    create();
                    block =
                            new LiquidBlock(
                                    flowing, BlockBehaviour.Properties.ofFullCopy(Blocks.WATER));
                    helper.register(id("sludge"), block);
                });
        event.register(
                Registries.ITEM,
                helper -> {
                    create();
                    bucket =
                            new BucketItem(
                                    source,
                                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1));
                    helper.register(id("sludge_bucket"), bucket);
                });
    }

    private static void create() {
        if (source == null) {
            source = new BaseFlowingFluid.Source(properties());
            flowing = new BaseFlowingFluid.Flowing(properties());
        }
    }

    @SubscribeEvent
    public static void onSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() ->
                FluidInteractionRegistry.addInteraction(
                        type,
                        new FluidInteractionRegistry.InteractionInformation(
                                NeoForgeMod.WATER_TYPE.value(),
                                Blocks.PRISMARINE.defaultBlockState())));
    }
}
