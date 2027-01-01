package dev.spiral.opt.mixin;

import dev.spiral.opt.Retained;
import net.minecraft.client.*;
import net.minecraft.client.renderer.*;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class WorldView {
    @Inject(method="renderLevel",at=@At("HEAD"),require=0)
    private void opt$enter(DeltaTracker ticks,boolean outline,Camera camera,GameRenderer renderer,
                           LightTexture light,Matrix4f view,Matrix4f projection,CallbackInfo ci) {
        Retained.enter(camera,projection);
    }
    @Inject(method="renderLevel",at=@At("RETURN"),require=0)
    private void opt$leave(CallbackInfo ci) { Retained.leave(); }
}
