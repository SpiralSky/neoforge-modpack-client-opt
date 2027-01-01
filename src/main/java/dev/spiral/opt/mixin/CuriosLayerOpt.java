package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="top.theillusivec4.curios.client.render.CuriosLayer", remap=false)
abstract class CuriosLayerOpt {}
