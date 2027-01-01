package dev.spiral.opt.mixin;

import dev.spiral.opt.SpikeBudgetProbe;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class SpikeFrames {
    @Inject(method="runTick(Z)V", at=@At("HEAD"))
    private void opt$start(boolean render, CallbackInfo ci) {
        SpikeBudgetProbe.beginFrame(System.nanoTime());
    }

    @Inject(method="runTick(Z)V", at=@At("RETURN"))
    private void opt$finish(boolean render, CallbackInfo ci) {
        String spike = SpikeBudgetProbe.endFrame(System.nanoTime());
        if (spike != null) System.out.println("OPT " + System.currentTimeMillis() + " " + spike);
    }
}
