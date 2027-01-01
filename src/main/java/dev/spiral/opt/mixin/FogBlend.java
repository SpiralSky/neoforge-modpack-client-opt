package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.spiral.opt.HotCaches;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(FogRenderer.class)
abstract class FogBlend {
    @Unique private static java.lang.ref.WeakReference<ClientLevel> opt$world = new java.lang.ref.WeakReference<>(null);
    @Unique private static long opt$tick, opt$chunks;
    @Unique private static Vec3 opt$position, opt$color;
    @Unique private static float opt$light;

    // Only the quart-biome convolution. Leave sky, weather, fluid and mod events live.
    @Redirect(method="setupColor",at=@At(value="INVOKE",target="Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 opt$blend(Vec3 pos, CubicSampler.Vec3Fetcher fetch,
            Camera camera, float partial, ClientLevel level, int distance, float darken,
            @Local(index=12) float light) {
        if (opt$world.get()==level && opt$tick==level.getGameTime() && opt$chunks==HotCaches.chunks &&
                light==opt$light && pos.equals(opt$position)) {
            if (HotCaches.COUNT) HotCaches.fogHits++;
            return opt$color;
        }
        Vec3 color=CubicSampler.gaussianSampleVec3(pos,fetch);
        if (opt$world.get()!=level) opt$world=new java.lang.ref.WeakReference<>(level);
        opt$tick=level.getGameTime();
        opt$chunks=HotCaches.chunks;
        opt$light=light;
        opt$position=pos;
        return opt$color=color;
    }
}
