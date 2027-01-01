package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.spiral.opt.*;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
abstract class Particles {
    @Unique private int opt$tick;

    @Inject(method="tick",at=@At("HEAD"))
    private void opt$clock(CallbackInfo ci) { opt$tick++; }

    @Inject(method="tickParticle",at=@At("HEAD"),cancellable=true)
    private void opt$tickFar(Particle p, CallbackInfo ci) {
        if (!Settings.INSTANCE.particles() || !Budget.CLIENT.busy() || !(p instanceof TextureSheetParticle)
            || ((opt$tick ^ System.identityHashCode(p)) & 1) == 0) return;
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        if (Pipeline.skip(null,p.getBoundingBox(),camera.getPosition(),null,Pipeline.EFFECT)) ci.cancel();
    }

    @WrapWithCondition(method="render",require=0,at=@At(value="INVOKE",
        target="Lnet/minecraft/client/particle/Particle;render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V"))
    private boolean opt$draw(Particle p, VertexConsumer out, Camera camera, float delta) {
        return Pipeline.particle(p,camera,delta);
    }
}
