package dev.spiral.opt.mixin;

import java.util.Map;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import top.theillusivec4.curios.api.client.CuriosRendererRegistry;
import top.theillusivec4.curios.api.client.ICurioRenderer;

/**
 * Direct static-field accessor for CuriosRendererRegistry.RENDERERS so CuriosLayerOpt can
 * perform zero-Optional Map.get(item) lookups without reflection.
 */
@Mixin(value = CuriosRendererRegistry.class, remap = false)
public interface CuriosRendererAccessor {
    @Accessor("RENDERERS")
    static Map<Item, ICurioRenderer> opt$getRenderers() {
        throw new AssertionError("Mixin accessor not transformed");
    }
}
