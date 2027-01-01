package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="net.irisshaders.iris.shadows.ShadowRenderer", remap=false)
abstract class IrisShadowOpt {}
