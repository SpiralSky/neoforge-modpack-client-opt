package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="com.atsuishio.superbwarfare.event.ClientEventHandler", remap=false)
abstract class SbwClientOpt {}
