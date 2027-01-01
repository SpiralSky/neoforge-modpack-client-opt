package dev.spiral.opt;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.data.ModelData;

public final class KineticRandom {
    private static final ThreadLocal<RandomSource> RNG=ThreadLocal.withInitial(() -> RandomSource.create(42L));

    public static ChunkRenderTypeSet types(BakedModel model, BlockState state) {
        var random=RNG.get();
        if (random==null) return model.getRenderTypes(state,RandomSource.create(42L),ModelData.EMPTY);
        RNG.set(null);
        try {
            random.setSeed(42L);
            return model.getRenderTypes(state,random,ModelData.EMPTY);
        } finally { RNG.set(random); }
    }
}
