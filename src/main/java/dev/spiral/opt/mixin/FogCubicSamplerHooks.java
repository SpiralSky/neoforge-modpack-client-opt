package dev.spiral.opt.mixin;

import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(FogRenderer.class)
abstract class FogCubicSamplerHooks {}
