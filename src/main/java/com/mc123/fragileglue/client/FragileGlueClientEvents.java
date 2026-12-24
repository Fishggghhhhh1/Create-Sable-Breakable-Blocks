package com.mc123.fragileglue.client;

import com.mc123.fragileglue.FragileGlueMod;
import com.mc123.fragileglue.FragileGlueStrengthTable;
import dev.simulated_team.simulated.index.SimClickInteractions;
import net.minecraft.world.InteractionResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.EventBusSubscriber.Bus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = FragileGlueMod.MODID, value = Dist.CLIENT)
public final class FragileGlueClientEvents {
    public static final FragileGlueClientHandler HANDLER = new FragileGlueClientHandler();

    private FragileGlueClientEvents() {
    }

    @SubscribeEvent
    public static void rightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getItemStack().is(FragileGlueMod.FRAGILE_GLUE.get())) {
            event.setUseBlock(TriState.FALSE);
            if (event.getLevel().isClientSide) {
                HANDLER.selectPos(event.getPos(), event.getEntity(), event.getItemStack());
            }
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void clientTick(ClientTickEvent.Post event) {
        FragileGlueDiagnosticsClient.onClientTick(event);
    }

    @EventBusSubscriber(modid = FragileGlueMod.MODID, value = Dist.CLIENT, bus = Bus.MOD)
    public static final class ModBusEvents {
        private ModBusEvents() {
        }

        @SubscribeEvent
        public static void clientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> SimClickInteractions.CLICK_INTERACTION_ENTRIES.add(HANDLER));
        }

        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(FragileGlueMod.FRAGILE_GLUE_ENTITY.get(), FragileGlueRenderer::new);
            FragileGlueMod.LOGGER.info("Registered Fragile Glue client renderer");
        }

        @SubscribeEvent
        public static void registerClientReloadListeners(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener(FragileGlueStrengthTable.createReloadListener());
        }
    }
}
