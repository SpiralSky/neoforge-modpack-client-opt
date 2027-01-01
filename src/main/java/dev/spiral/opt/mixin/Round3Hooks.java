package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = {
    "xaero.map.MapWriter",
    "xaero.common.minimap.write.MinimapWriter",
    "xaero.map.MapProcessor",
    "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager"
}, remap = false)
public abstract class Round3Hooks {}
