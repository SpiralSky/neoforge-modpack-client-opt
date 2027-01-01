package dev.spiral.opt.mixin;

import dev.spiral.opt.Profile;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class Render {
    @Unique private long opt$start;
    @Inject(method="render", at=@At("HEAD"))
    private void opt$begin(CallbackInfo ci) { opt$start = System.nanoTime(); }
    @Inject(method="render", at=@At("RETURN"))
    private void opt$end(CallbackInfo ci) { Profile.span("gameRender", opt$start); }
}
