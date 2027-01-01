package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.spiral.opt.AsyncMapLight;
import java.io.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xaero.map.misc.ConsistentBitArray;

@Pseudo
@Mixin(targets="xaero.map.region.texture.RegionTexture",remap=false)
abstract class XaeroHeights {
    @Shadow protected ConsistentBitArray heightValues;
    @Shadow protected ConsistentBitArray topHeightValues;
    @Unique private static final long[] opt$written = new long[0];

    @Inject(method="writeCacheMapData",at=@At("HEAD"))
    private void opt$prepare(CallbackInfo ci) {
        if (heightValues != null && topHeightValues != null) {
            AsyncMapLight.shared().offerHeights(heightValues.getData());
            AsyncMapLight.shared().offerHeights(topHeightValues.getData());
        }
    }

    // Each returned array feeds just one writeLong loop. Keep stream ownership here.
    @WrapOperation(method="writeCacheMapData",at=@At(value="INVOKE",
        target="Lxaero/map/misc/ConsistentBitArray;getData()[J"),require=2)
    private long[] opt$write(ConsistentBitArray bits,Operation<long[]> original,
                            @Local(argsOnly=true) DataOutputStream out) throws IOException {
        long[] data = original.call(bits);
        return AsyncMapLight.shared().writeHeights(data,out) ? opt$written : data;
    }
}
