package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.*;

// Adapters.postApply patches only these pinned classes.
@Pseudo @Mixin(targets={"xaero.map.MapProcessor", "xaero.map.region.MapTileChunk",
        "xaero.map.region.texture.RegionTexture"}, remap=false)
abstract class RegionHooks {}
