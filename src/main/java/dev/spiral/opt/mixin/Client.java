package dev.spiral.opt.mixin;

import dev.spiral.opt.*;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class Client {
    @Unique private long opt$frame;
    @Unique private long opt$tick;
    @Inject(method={"updateLevelInEngines","close"},at=@At("HEAD"),require=0)
    private void opt$retire(CallbackInfo ci) { Retained.clear(); }

    @Inject(method="onResourceLoadFinished", at=@At("HEAD"))
    private void opt$ready(CallbackInfo ci) { Profile.mark("resourcesReady"); }

    @Inject(method="runTick", at=@At("HEAD"))
    private void opt$begin(CallbackInfo ci) { opt$frame = System.nanoTime(); }

    @Inject(method="runTick", at=@At("RETURN"))
    private void opt$end(CallbackInfo ci) {
        if (Settings.INSTANCE.adaptive() || Settings.INSTANCE.particles() || Settings.INSTANCE.lights())
            Budget.CLIENT.frame(System.nanoTime() - opt$frame);
        if (Settings.INSTANCE.profile()) {
            Profile.span("frameIncludingWait", opt$frame);
            Profile.snapshot();
        }
    }

    @Inject(method="tick", at=@At("HEAD"))
    private void opt$startTick(CallbackInfo ci) { opt$tick = System.nanoTime(); }

    @Inject(method="tick", at=@At("RETURN"))
    private void opt$endTick(CallbackInfo ci) {
        if (Settings.INSTANCE.profile()) Profile.span("clientTick", opt$tick);
    }
}
