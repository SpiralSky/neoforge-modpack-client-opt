package dev.spiral.opt.mixin;

import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = OcclusionCuller.class, remap = false, priority = 1)
abstract class OcclusionArgsHooks {}
