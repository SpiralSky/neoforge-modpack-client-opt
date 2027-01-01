package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.spiral.opt.Retained;
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter;
import net.caffeinemc.mods.sodium.client.render.immediate.model.ModelCuboid;
import org.spongepowered.asm.mixin.*;

@Pseudo @Mixin(targets="net.caffeinemc.mods.sodium.client.render.immediate.model.EntityRenderer",remap=false)
abstract class Cuboids {
    @WrapMethod(method="renderCuboid",require=0)
    private static void opt$model(PoseStack.Pose pose,VertexBufferWriter out,ModelCuboid asset,
                                  int light,int overlay,int color,Operation<Void> original) {
        Retained.model(pose,out,asset,light,overlay,color,original);
    }
}
