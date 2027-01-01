package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="dev.emi.emi.search.EmiSearch", remap=false)
abstract class EmiSearchOpt {}
