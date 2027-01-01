package dev.spiral.opt.mixin;

import dev.spiral.opt.RegionMemo;
import org.spongepowered.asm.mixin.*;

@Pseudo @Mixin(targets="xaero.map.region.MapRegion", remap=false)
abstract class RegionOwner implements RegionMemo.Owner {
    @Unique private final RegionMemo opt$memo = new RegionMemo();
    public RegionMemo opt$memo() { return opt$memo; }
}
