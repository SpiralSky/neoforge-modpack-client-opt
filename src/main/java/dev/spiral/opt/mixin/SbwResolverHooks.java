package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = {"nl.smartstreamlabs.sbwdroneconfig.SbwEntityResolver",
                  "nl.smartstreamlabs.sbwdroneconfig.SbwItemResolver"}, remap = false)
abstract class SbwResolverHooks {}
