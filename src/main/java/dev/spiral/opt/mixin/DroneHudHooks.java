package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="com.mrakula.superbwarfaredronehud.client.overlay.FPVOverlayRenderer", remap=false)
abstract class DroneHudHooks {}
