package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="org.mtr.render.RenderVehicles", remap=false)
abstract class MtrRenderVehiclesMixin {}
