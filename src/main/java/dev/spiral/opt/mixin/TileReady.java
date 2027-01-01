package dev.spiral.opt.mixin;

import dev.spiral.opt.HotCaches;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="xaero.map.region.texture.LeafRegionTexture",remap=false)
abstract class TileReady implements HotCaches.Tile {
    @Unique private volatile boolean opt$uploadable;
    public void opt$ready(boolean value) { opt$uploadable=value; }

    /**
     * @author Spiral
     * @reason Read the load-state threshold directly on the scanned texture.
     */
    @Overwrite public boolean canUpload() {
        if (HotCaches.COUNT) HotCaches.tileReads++;
        return opt$uploadable;
    }
}
