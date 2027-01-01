package dev.spiral.opt;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;

@Mod(value = "iliekguns67_opt", dist = Dist.CLIENT)
public final class Opt {
    public Opt(net.neoforged.bus.api.IEventBus bus) {
        if (Adapters.flag("biomeCorners")) {
            bus.addListener((net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)
                    resources -> QuartCache.reload()));
        }
        Profile.mark("constructor");
    }
}
