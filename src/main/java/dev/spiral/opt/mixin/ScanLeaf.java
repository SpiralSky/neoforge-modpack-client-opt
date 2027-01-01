package dev.spiral.opt.mixin;

import dev.spiral.opt.TextureScan;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import xaero.map.region.MapTileChunk;

@Pseudo @Mixin(targets="xaero.map.region.texture.LeafRegionTexture",remap=false)
abstract class ScanLeaf implements TextureScan.Dirty {
    @Unique private boolean opt$bound, opt$pending;
    public void opt$bind() { opt$bound=true; }
    public boolean opt$dirty() { return opt$pending; }
    public void opt$dirty(boolean value) { opt$pending=value; }

    @Redirect(method="preUpload",at=@At(value="INVOKE",
        target="Lxaero/map/region/MapTileChunk;getToUpdateBuffers()Z"))
    private boolean opt$pendingUpload(MapTileChunk owner) {
        if (!opt$bound) return owner.getToUpdateBuffers();
        boolean pending=opt$pending;
        if (!pending) TextureScan.cleanRead();
        return pending;
    }
}
