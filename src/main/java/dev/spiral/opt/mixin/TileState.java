package dev.spiral.opt.mixin;

import dev.spiral.opt.HotCaches;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xaero.map.region.texture.LeafRegionTexture;

@Pseudo
@Mixin(targets="xaero.map.region.MapTileChunk",remap=false)
abstract class TileState {
    @Shadow private byte loadState;
    @Shadow private LeafRegionTexture leafTexture;

    // 1.47.0 starts at zero. Both subsequent PUTFIELD sites publish readiness.
    @Inject(method={"setLoadState","readCacheData"},at=@At("RETURN"))
    private void opt$publish(CallbackInfo ci) {
        ((HotCaches.Tile)leafTexture).opt$ready(loadState>=2);
    }
}
