package dev.spiral.opt.mixin;

import com.mojang.blaze3d.vertex.*;
import dev.spiral.opt.Retained;
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter;
import net.caffeinemc.mods.sodium.client.model.quad.ModelQuadView;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo @Mixin(targets="net.caffeinemc.mods.sodium.client.render.immediate.model.BakedModelEncoder",remap=false)
abstract class BakedEncoder {
    @Inject(method="writeQuadVertices(Lnet/caffeinemc/mods/sodium/api/vertex/buffer/VertexBufferWriter;Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/caffeinemc/mods/sodium/client/model/quad/ModelQuadView;IIIZ)V",
        at=@At("HEAD"),cancellable=true)
    private static void opt$quad(VertexBufferWriter out, PoseStack.Pose pose, ModelQuadView quad,
            int color,int light,int overlay,boolean multiply,CallbackInfo ci) {
        if (Retained.baked(out,pose,quad,color,light,overlay,multiply,((NormalPose)(Object)pose).opt$trusted()))
            ci.cancel();
    }
}
