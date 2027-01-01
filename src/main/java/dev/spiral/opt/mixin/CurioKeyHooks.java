package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="top.theillusivec4.curios.Curios", remap=false)
abstract class CurioKeyHooks {}
