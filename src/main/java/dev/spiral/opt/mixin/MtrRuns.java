package dev.spiral.opt.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.spiral.opt.AsyncMapLight;
import dev.spiral.opt.HotCaches;
import org.mtr.tool.Drawing;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="org.mtr.map.MapTileResource",remap=false)
abstract class MtrRuns {
    @Inject(method="generate",at=@At("RETURN"))
    private void opt$queue(byte[] previous,CallbackInfoReturnable<byte[]> ci) {
        AsyncMapLight.shared().offerTile(ci.getReturnValue());
    }

    @Inject(method="lambda$dataUpdated$0",at=@At("HEAD"),cancellable=true)
    private static void opt$draw(byte[] data,boolean[] empty,VertexConsumer consumer,CallbackInfo ci) {
        var runs = AsyncMapLight.shared().tile(data);
        if (runs == null) return;
        if (HotCaches.COUNT) HotCaches.Structural.hit(0);
        var drawing = new Drawing(consumer);
        runs.draw((x,y,width,color)->{
            drawing.setVerticesWH(x,y,width,1).setColor(color).draw();
            empty[0] = false;
        });
        if (empty[0]) drawing.setVertices(0,0,1,1).setColor(0).draw();
        ci.cancel();
    }
}
