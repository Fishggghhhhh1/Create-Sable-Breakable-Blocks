package com.mc123.fragileglue.client;

import com.mc123.fragileglue.FragileGlueEntity;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/**
 * The region is drawn by Simulated/Veil's Outliner in FragileGlueClientHandler, so this
 * entity renderer only satisfies EntityRenderDispatcher's non-null renderer contract.
 */
public class FragileGlueRenderer extends EntityRenderer<FragileGlueEntity> {
    public FragileGlueRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(FragileGlueEntity entity) {
        return ResourceLocation.parse("");
    }

    @Override
    public boolean shouldRender(FragileGlueEntity entity, Frustum frustum, double x, double y, double z) {
        return false;
    }
}
