package dev.spiral.opt.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.spiral.opt.TextureScan;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xaero.map.region.MapTileChunk;
import xaero.map.region.texture.LeafRegionTexture;

@Pseudo @Mixin(targets="xaero.map.region.MapRegion",remap=false)
abstract class ScanRegion {
    @Unique private TextureScan opt$scan;

    // Release references even when the region object survives cleanup.
    @Inject(method="clean",at=@At("HEAD"))
    private void opt$discard(CallbackInfo ci) { opt$scan=null; }

    // Keep the original array read and null branch. The leaf is assigned once
    // in the exact tile constructor. Export tiles can override the accessor.
    @Redirect(method="getTexture(II)Lxaero/map/region/texture/LeafRegionTexture;",
        at=@At(value="INVOKE",target="Lxaero/map/region/MapTileChunk;getLeafTexture()Lxaero/map/region/texture/LeafRegionTexture;"))
    private LeafRegionTexture opt$lookup(MapTileChunk tile, int x, int z) {
        if (!RenderSystem.isOnRenderThread() || tile.getClass()!=MapTileChunk.class)
            return tile.getLeafTexture();
        TextureScan scan=opt$scan;
        if (scan==null) opt$scan=scan=new TextureScan();
        int index=x*8+z;
        var leaf=(LeafRegionTexture)scan.lookup(index,tile);
        if (leaf==null) {
            TextureScan.bypass();
            leaf=tile.getLeafTexture();
            scan.remember(index,tile,leaf);
        }
        return leaf;
    }
}
