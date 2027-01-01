package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.spiral.opt.*;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class Entities {
    @ModifyReturnValue(method="shouldRender", at=@At("RETURN"))
    private boolean opt$visible(boolean visible, Entity e, Frustum f, double x, double y, double z) {
        return Pipeline.entity(visible,e,x,y,z);
    }
    @Inject(method="render",at=@At("HEAD"),require=0)
    private void opt$enter(Entity e, double x, double y, double z, float yaw, float partial,
            com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource out,
            int light, CallbackInfo ci) { Retained.push(e instanceof net.minecraft.world.entity.item.ItemEntity ? 3 : 2,
                e.getClass()==net.minecraft.world.entity.animal.Cow.class); }
    @Inject(method="render",at=@At("RETURN"),require=0)
    private void opt$leave(CallbackInfo ci) { Retained.pop(); }
}
