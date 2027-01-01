package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.*;

// Adapters inspects the completed method after other injectors have run.
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller", priority=500, remap=false)
abstract class FogArguments {}
