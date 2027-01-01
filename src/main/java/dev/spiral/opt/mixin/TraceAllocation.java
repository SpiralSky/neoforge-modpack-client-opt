package dev.spiral.opt.mixin;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import dev.spiral.opt.Retained;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Installed only in the isolated functional check. */
@Mixin(ByteBufferBuilder.class)
abstract class TraceAllocation {
    @Inject(method="reserve",at=@At("RETURN"))
    private void opt$source(int size,CallbackInfoReturnable<Long> ci) {
        Retained.recordOrigin(ci.getReturnValueJ());
    }
}
