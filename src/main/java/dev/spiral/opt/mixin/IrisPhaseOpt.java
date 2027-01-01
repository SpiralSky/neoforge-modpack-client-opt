package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="net.irisshaders.iris.pipeline.IrisRenderingPipeline", remap=false)
abstract class IrisPhaseOpt {}
