package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(priority=100, remap=false, targets={
    "xaero.map.MapWriter",
    "xaero.common.minimap.write.MinimapWriter",
    "xaero.map.MapProcessor",
    "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager",
    "net.minecraft.client.Minecraft",
    "net.minecraft.client.gui.Gui",
    "net.minecraft.client.particle.ParticleEngine",
    "net.minecraft.client.renderer.entity.EntityRenderDispatcher",
    "net.neoforged.neoforge.client.ClientHooks",
    "net.minecraft.client.renderer.GameRenderer",
    "net.minecraft.client.renderer.LevelRenderer",
    "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer",
    "foundry.veil.forge.impl.ForgeRenderTypeStageHandler",
    "foundry.veil.api.client.render.shader.ShaderManager",
    "net.minecraft.client.multiplayer.ClientPacketListener",
    "net.minecraft.core.MappedRegistry",
    "com.mojang.blaze3d.systems.RenderSystem"
})
abstract class TailHooks {}
