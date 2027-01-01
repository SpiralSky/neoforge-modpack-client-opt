package dev.spiral.opt.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.spiral.opt.QuartCache;
import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(BiomeManager.class)
abstract class BiomeCorners {
    @Unique private final QuartCache opt$corners = opt$newCache();

    @Unique private static QuartCache opt$newCache() {
        return RenderSystem.isOnRenderThread() ? QuartCache.configured() : null;
    }

    @Shadow private static double getFiddledDistance(long seed, int x, int y, int z,
                                                     double dx, double dy, double dz) {
        throw new AssertionError();
    }

    // Vanilla supplies each of the eight quart corners after its -2 block shift.
    @Redirect(method="getBiome", at=@At(value="INVOKE",
        target="Lnet/minecraft/world/level/biome/BiomeManager;getFiddledDistance(JIIIDDD)D"))
    private double opt$distance(long seed, int x, int y, int z, double dx, double dy, double dz) {
        if (opt$corners == null || !opt$corners.owned())
            return getFiddledDistance(seed, x, y, z, dx, dy, dz);
        return opt$corners.distanceFromOwner(seed, x, y, z, dx, dy, dz);
    }
}
