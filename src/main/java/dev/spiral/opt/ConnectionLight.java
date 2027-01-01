package dev.spiral.opt;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;

public final class ConnectionLight {
    private static final ThreadLocal<BlockPos.MutableBlockPos> POS =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

    public static int sample(double x,double y,double z,ClientLevel level) {
        var pos=POS.get();
        // Nested queries must not move the outer sky sample.
        POS.set(null);
        try {
            BlockPos p=pos==null ? BlockPos.containing(x,y,z) : pos.set(x,y,z);
            return LightTexture.pack(level.getBrightness(LightLayer.BLOCK,p),level.getBrightness(LightLayer.SKY,p));
        } finally { POS.set(pos); }
    }
}
