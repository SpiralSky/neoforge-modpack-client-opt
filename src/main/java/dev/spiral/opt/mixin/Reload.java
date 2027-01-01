package dev.spiral.opt.mixin;

import dev.spiral.opt.*;
import net.minecraft.server.packs.resources.*;
import net.minecraft.server.packs.PackType;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ReloadableResourceManager.class)
abstract class Reload {
    @Shadow @Final private PackType type;
    @Unique private JsonStore opt$store;
    @Unique private long opt$start;

    @Inject(method="createReload", at=@At("HEAD"))
    private void opt$begin(CallbackInfoReturnable<ReloadInstance> ci) {
        opt$start = System.nanoTime();
        if (type == PackType.CLIENT_RESOURCES) {
            if (Settings.INSTANCE.json()) opt$store = JsonStore.begin();
            if (Settings.INSTANCE.compiled()) Draws.clear();
            Retained.clear();
        }
    }

    @Inject(method="createReload", at=@At("RETURN"))
    private void opt$end(CallbackInfoReturnable<ReloadInstance> ci) {
        if (type == PackType.CLIENT_RESOURCES ) {
            long start = opt$start;
            AtlasReload.track(ci.getReturnValue().done());
            JsonStore store = opt$store;
            opt$store = null;
            ci.getReturnValue().done().whenComplete((value, error) -> {
                if (store != null) store.finish(error == null);
                Profile.phase(error == null ? "resourceReload" : "failedReload", start);
            });
        }
    }
}
