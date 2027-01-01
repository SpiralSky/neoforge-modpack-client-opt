package dev.spiral.opt.mixin;

import dev.spiral.opt.FrameVisibility;
import net.minecraft.client.renderer.culling.Frustum;
import org.joml.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(Frustum.class)
abstract class CameraVisibility implements FrameVisibility.Camera {
    @Override public FrameVisibility opt$snapshot() {
        return FrameVisibility.snapshot(opt$queries);
    }

    @Shadow @Final private FrustumIntersection intersection;
    @Shadow @Final private Matrix4f matrix;
    @Shadow private double camX,camY,camZ;

    @Inject(method="prepare",at=@At("RETURN"))
    private void opt$camera(double x,double y,double z,CallbackInfo ci) {
        opt$queries = FrameVisibility.prepare(intersection,matrix,x,y,z);
    }

    @Inject(method="offsetToFullyIncludeCameraCube",at=@At("RETURN"))
    private void opt$offset(int step,CallbackInfoReturnable<Frustum> ci) {
        opt$queries = FrameVisibility.prepare(intersection,matrix,camX,camY,camZ);
    }

    @Unique private FrameVisibility.Queries opt$queries;

    @Redirect(method="cubeInFrustum",at=@At(value="INVOKE",
        target="Lorg/joml/FrustumIntersection;testAab(FFFFFF)Z"))
    private boolean opt$bounds(FrustumIntersection planes,float a,float b,float c,float d,float e,float f) {
        return FrameVisibility.test(opt$queries,planes,a,b,c,d,e,f);
    }
}
