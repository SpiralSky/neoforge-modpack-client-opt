package dev.spiral.opt.mixin;

import com.mojang.blaze3d.platform.GlDebug;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GlDebug.class)
abstract class DebugUpload {
    @Unique private static int opt$errors;
    @Inject(method="printDebugLog",at=@At("HEAD"),require=0)
    private static void opt$trace(int source,int type,int id,int severity,int length,long msg,long user,CallbackInfo ci) {
        if (type == 0x824C && Boolean.getBoolean("opt.diagnostics") && opt$errors++ < 2)
            new Exception("OPT GL caller").printStackTrace();
    }
}
