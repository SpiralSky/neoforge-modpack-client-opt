package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.spiral.opt.*;
import net.minecraft.client.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
abstract class Blocks {
    @Shadow public Camera camera;

    @ModifyExpressionValue(method="render",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;shouldRender(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/phys/Vec3;)Z"))
    private boolean opt$visible(boolean visible, BlockEntity be, @Local BlockEntityRenderer<BlockEntity> renderer) {
        return Pipeline.block(visible,be,camera,renderer);
    }
    @Inject(method="render",at=@At("HEAD"),require=0)
    private void opt$enter(CallbackInfo ci) { Retained.push(1); }
    @Inject(method="render",at=@At("RETURN"),require=0)
    private void opt$leave(CallbackInfo ci) { Retained.pop(); }
}
