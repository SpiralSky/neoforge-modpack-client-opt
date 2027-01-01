package dev.spiral.opt;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.block.model.BakedQuad;
import java.util.List;

public final class Draws {
    private static final DrawRegistry<BakedQuad> REGISTRY = new DrawRegistry<>(
        q -> q.getClass() == BakedQuad.class && q.getVertices().length == 32
            ? q.getSprite().contents().name().getNamespace() : null,
        q -> q.isTinted() ? q.getTintIndex() : -1, BakedQuad[]::new);

    public static DrawRegistry.Batch<BakedQuad> compile(List<BakedQuad> list) {
        return Settings.INSTANCE.compiled() && RenderSystem.isOnRenderThread() ? REGISTRY.compile(list) : null;
    }
    public static void clear() { REGISTRY.clear(); }
}
