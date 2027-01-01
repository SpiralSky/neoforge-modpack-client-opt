package dev.spiral.opt.mixin;

import org.spongepowered.asm.mixin.*;

// Adapters.postApply applies MinimapFboPatch only when xaeroFboCache=true and pinned digest matches.
@Pseudo @Mixin(targets = "xaero.common.minimap.render.MinimapFBORenderer", remap = false)
abstract class MinimapFboHooks {}
