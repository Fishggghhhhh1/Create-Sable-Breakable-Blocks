package com.mc123.fragileglue.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mc123.fragileglue.FragileGlueSplitHandler;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.heat.SubLevelHeatMapManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Wraps Sable's synchronous heat-map split so Fragile Glue can inspect the old source
 * sub-level before the split, capture every fragment through a SplitListener, and then
 * rebuild the glue regions for the resulting sub-levels.
 */
@Mixin(SubLevelHeatMapManager.class)
public abstract class SubLevelHeatMapManagerSplitMixin {
    @Shadow
    @Final
    private ServerSubLevel subLevel;

    @WrapMethod(method = "split")
    private void fragileglue$wrapSplit(Operation<Void> original) {
        FragileGlueSplitHandler.SplitContext context = FragileGlueSplitHandler.begin(this.subLevel);
        boolean successful = false;
        try {
            original.call();
            successful = true;
        } finally {
            FragileGlueSplitHandler.end(context, successful);
        }
    }
}
