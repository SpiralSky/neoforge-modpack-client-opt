package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="xaero.map.region.texture.RegionTexture", remap=false)
abstract class XaeroHeightHooks {}
