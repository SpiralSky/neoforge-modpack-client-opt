package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets={"net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList",
                "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager"},
       priority=500,remap=false)
abstract class SpriteLists {}
