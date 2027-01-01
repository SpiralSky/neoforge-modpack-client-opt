package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.spiral.opt.*;
import java.util.HashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets="stepsword.mahoutsukai.render.RenderUtils", remap=false)
abstract class MahouPasses {
    // Both 1.36.32 passes explicitly handle a null set. Each draw requires a
    // Mahou entity. Never substitute a filtered set (it could change draw order).
    @WrapOperation(method={"faeRenders","entityRenders"}, at=@At(value="INVOKE",
        target="Lstepsword/mahoutsukai/proxy/ClientProxy;getAllEntities(Lnet/minecraft/client/multiplayer/ClientLevel;)Ljava/util/HashSet;"))
    private static HashSet<Entity> opt$candidates(ClientLevel level, Operation<HashSet<Entity>> original) {
        if (level != null && Presence.noMahou(level.entitiesForRendering())) {
            if (HotCaches.COUNT) HotCaches.skippedSets++;
            return null;
        }
        return original.call(level);
    }
}
