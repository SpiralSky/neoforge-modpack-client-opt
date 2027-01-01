package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer", remap=false)
abstract class CreateKineticRendererMixin {}
