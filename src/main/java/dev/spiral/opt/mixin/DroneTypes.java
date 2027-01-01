package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.spiral.opt.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="nl.smartstreamlabs.sbwdroneconfig.SbwCompat", remap=false)
abstract class DroneTypes {
    @Unique private static final RenderPredicates.Types<ResourceLocation> opt$types = new RenderPredicates.Types<>();

    // 1.0.6 compares the registry name against a fixed list of eight IDs.
    @WrapMethod(method="isSupportedDrone")
    private static boolean opt$drone(Entity entity, Operation<Boolean> original) {
        if (entity == null || entity.level() == null || !entity.level().isClientSide() || !RenderSystem.isOnRenderThread()
                || !Settings.INSTANCE.compileFor("sbwdroneconfig")) return original.call(entity);
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (key == null) return original.call(entity);
        Boolean result = opt$types.get(key);
        if (result != null) return result;
        boolean drone = original.call(entity);
        opt$types.put(key, drone);
        Profile.count("droneTypesCompiled");
        return drone;
    }
}
