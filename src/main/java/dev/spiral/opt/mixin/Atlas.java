package dev.spiral.opt.mixin;

import dev.spiral.opt.Profile;
import net.minecraft.client.renderer.texture.SpriteLoader;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SpriteLoader.class)
abstract class Atlas {
    @Unique private long opt$start;
    @Inject(method="stitch", at=@At("HEAD"))
    private void opt$begin(CallbackInfoReturnable<?> ci) { opt$start = System.nanoTime(); }
    @Inject(method="stitch", at=@At("RETURN"))
    private void opt$end(CallbackInfoReturnable<?> ci) { Profile.phase("atlasStitch", opt$start); }
}
