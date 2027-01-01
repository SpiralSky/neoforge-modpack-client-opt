package dev.spiral.opt.mixin;

import dev.spiral.opt.RenderWork;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import java.util.function.BiConsumer;
import org.spongepowered.asm.mixin.*;
import xaero.map.region.MapLayer;

@Pseudo
@Mixin(targets="xaero.map.region.LayeredRegionManager", remap=false)
abstract class MapLayers {
    @Shadow @Final private Int2ObjectMap<MapLayer> mapLayers;

    /**
     * @author Spiral
     * @reason Avoid scanning the entire hash table for a lone surface layer.
     */
    @Overwrite public void applyToEachLoadedLayer(BiConsumer<Integer,MapLayer> action) {
        RenderWork.layers(mapLayers, action);
    }
}
