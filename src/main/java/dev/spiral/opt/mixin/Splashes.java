package dev.spiral.opt.mixin;

import dev.spiral.opt.Settings;
import java.util.List;
import net.minecraft.client.resources.SplashManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(SplashManager.class)
abstract class Splashes {
    @Shadow protected abstract List<String> prepare(ResourceManager resources, ProfilerFiller profiler);
    @Shadow protected abstract void apply(List<String> data, ResourceManager resources, ProfilerFiller profiler);
    @Unique private ResourceManager opt$pending;
    @Unique private boolean opt$loading;

    // Keep the reload barrier. First title use after apply resolves only this cosmetic asset.
    @Inject(method="prepare(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)Ljava/util/List;",
            at=@At("HEAD"), cancellable=true)
    private void opt$later(CallbackInfoReturnable<List<String>> ci) {
        if (Settings.INSTANCE.defer() && !opt$loading) ci.setReturnValue(List.of());
    }

    @Inject(method="apply(Ljava/util/List;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V",
            at=@At("HEAD"), cancellable=true)
    private void opt$schedule(List<String> data, ResourceManager resources, ProfilerFiller profiler, CallbackInfo ci) {
        if (Settings.INSTANCE.defer() && !opt$loading) {
            opt$pending = resources;
            ci.cancel();
        }
    }

    @Inject(method="getSplash", at=@At("HEAD"))
    private void opt$resolve(CallbackInfoReturnable<?> ci) {
        ResourceManager resources = opt$pending;
        if (resources == null) return;
        opt$pending = null;
        opt$loading = true;
        try {
            var profiler = InactiveProfiler.INSTANCE;
            apply(prepare(resources,profiler),resources,profiler);
        } finally { opt$loading = false; }
    }
}
