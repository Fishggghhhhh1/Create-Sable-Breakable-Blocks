package com.mc123.fragileglue;

import com.mc123.fragileglue.network.FragileGlueNetwork;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeHolder;
import dev.ryanhcode.sable.sublevel.plot.heat.SubLevelHeatMapManager;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

/**
 * Fragile Glue: a Create: Aeronautics (Simulated) addon.
 *
 * <p>The item and region entity copy Honey Glue's two-click area selection workflow. Instead
 * of gluing blocks together, a covered block becomes "fragile like leaves" for Sable's
 * sub-level collision callback. The required impact velocity is derived from the block's
 * vanilla hardness.</p>
 */
@Mod(FragileGlueMod.MODID)
public final class FragileGlueMod {
    public static final String MODID = "fragileglue";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, MODID);
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MODID);

    /** Honey Glue has stacksTo(1).durability(100); Fragile Glue deliberately copies that. */
    public static final DeferredHolder<Item, FragileGlueItem> FRAGILE_GLUE = ITEMS.register(
            "fragile_glue",
            () -> new FragileGlueItem(new Item.Properties().stacksTo(1).durability(100))
    );

    public static final DeferredHolder<EntityType<?>, EntityType<FragileGlueEntity>> FRAGILE_GLUE_ENTITY =
            ENTITY_TYPES.register("fragile_glue", () -> EntityType.Builder
                    .<FragileGlueEntity>of(FragileGlueEntity::new, MobCategory.MISC)
                    .sized(0.1F, 0.1F)
                    .clientTrackingRange(10)
                    .updateInterval(Integer.MAX_VALUE)
                    .fireImmune()
                    .build(ResourceLocation.fromNamespaceAndPath(MODID, "fragile_glue").toString()));

    public FragileGlueMod(IEventBus modBus, ModContainer container) {
        ITEMS.register(modBus);
        ENTITY_TYPES.register(modBus);
        modBus.addListener(this::addCreative);
        modBus.addListener(FragileGlueStrengthTable::onCommonSetup);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(FragileGlueStrengthTable::onServerStarted);
        NeoForge.EVENT_BUS.addListener(FragileGlueStrengthTable::onAddReloadListener);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        SubLevelHeatMapManager.addSplitListener(FragileGlueSplitHandler::onFragment);
        FragileGlueNetwork.init();
        LOGGER.info("Fragile Glue initialized");
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(FRAGILE_GLUE.get());
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        long recipeCount = event.getServer().getRecipeManager().getRecipes().stream()
                .map(RecipeHolder::id)
                .filter(id -> id.getNamespace().equals(MODID))
                .count();
        LOGGER.info("Fragile Glue says: item={}, loadedRecipes={}",
                FragileGlueMod.FRAGILE_GLUE.getId(), recipeCount);
    }

    private void onServerTick(ServerTickEvent.Post event) {
        FragileGluePendingBreaks.processAll();
        FragileGlueSplitHandler.processPending();
        FragileGlueDeferredSections.processAll();
    }
}
