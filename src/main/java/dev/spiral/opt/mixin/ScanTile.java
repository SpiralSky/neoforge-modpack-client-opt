package dev.spiral.opt.mixin;

import dev.spiral.opt.TextureScan;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xaero.map.region.MapTileChunk;
import xaero.map.region.texture.LeafRegionTexture;

@Pseudo @Mixin(targets="xaero.map.region.MapTileChunk",remap=false)
abstract class ScanTile {
    @Shadow private LeafRegionTexture leafTexture;
    @Shadow private boolean toUpdateBuffers;
    @Unique private TextureScan.Dirty opt$storage;

    @Inject(method="<init>",at=@At("RETURN"))
    private void opt$bindLeaf(CallbackInfo ci) {
        if (((Object)this).getClass()==MapTileChunk.class && leafTexture instanceof TextureScan.Dirty storage) {
            opt$storage=storage;
            storage.opt$bind();
        }
    }

    // Redirect every writer, including cleanup and successful direct rebuild.
    // A second mirrored flag would race with writer-thread clears.
    @Redirect(method={"setToUpdateBuffers","updateBuffers","clean"},require=3,allow=3,
        at=@At(value="FIELD",opcode=org.objectweb.asm.Opcodes.PUTFIELD,
            target="Lxaero/map/region/MapTileChunk;toUpdateBuffers:Z"))
    private void opt$write(MapTileChunk self, boolean value) {
        if (opt$storage==null) toUpdateBuffers=value;
        else opt$storage.opt$dirty(value);
    }

    @Redirect(method="getToUpdateBuffers",at=@At(value="FIELD",opcode=org.objectweb.asm.Opcodes.GETFIELD,
        target="Lxaero/map/region/MapTileChunk;toUpdateBuffers:Z"))
    private boolean opt$read(MapTileChunk self) {
        return opt$storage==null ? toUpdateBuffers : opt$storage.opt$dirty();
    }
}
