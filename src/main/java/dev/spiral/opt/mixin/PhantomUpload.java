package dev.spiral.opt.mixin;

import dev.spiral.opt.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Registration on reload workers may precede allocation of block atlas
 * level zero. Defer before renderTick consumes the mod's hasChanged bit. */
@Pseudo @Mixin(targets="com.railwayteam.railways.content.custom_tracks.phantom.PhantomSpriteManager",remap=false)
abstract class PhantomUpload {
    @Inject(method="renderTick()V",at=@At("HEAD"),cancellable=true,require=0)
    private static void opt$defer(CallbackInfo ci) {
        if (AtlasReload.busy() && Settings.INSTANCE.compileFor("railways")) {
            AtlasReload.deferred++;
            ci.cancel();
        } else AtlasReload.allowed++;
    }
}
