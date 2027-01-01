package dev.spiral.opt.mixin;

import dev.spiral.opt.FrameVisibility;
import org.joml.FrustumIntersection;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.viewport.frustum.SimpleFrustum",remap=false)
abstract class SodiumVisibility {
    @Unique private FrameVisibility.Queries opt$queries;

    @Inject(method="<init>",at=@At("RETURN"))
    private void opt$capture(FrustumIntersection planes,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        opt$queries = FrameVisibility.current();
    }

    @Redirect(method="testAab",at=@At(value="INVOKE",
        target="Lorg/joml/FrustumIntersection;testAab(FFFFFF)Z"))
    private boolean opt$bounds(FrustumIntersection planes,float a,float b,float c,float d,float e,float f) {
        return FrameVisibility.sodium(opt$queries,planes,a,b,c,d,e,f);
    }
}
