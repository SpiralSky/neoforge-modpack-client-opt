package dev.spiral.opt.mixin;

import dev.spiral.opt.RenderWork;
import it.unimi.dsi.fastutil.objects.ReferenceCollection;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSectionCache", remap=false)
abstract class SectionExpiry {
    @Redirect(method="cleanup", at=@At(value="INVOKE",
        target="Lit/unimi/dsi/fastutil/objects/ReferenceCollection;removeIf(Ljava/util/function/Predicate;)Z"))
    private boolean opt$prefix(ReferenceCollection<Object> values, Predicate<Object> expired) {
        return RenderWork.expire(values, expired);
    }
}
