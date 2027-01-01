package dev.spiral.opt.mixin;

import dev.spiral.opt.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;

@Mixin(ItemEntityRenderer.class)
abstract class Items {
    @Inject(method = "render(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), cancellable = true)
    private void opt$drop(ItemEntity drop, float yaw, float delta, PoseStack stack,
                          MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (!Settings.INSTANCE.cull()) return;
        Minecraft mc = Minecraft.getInstance();
        if (Settings.INSTANCE.skipDrop(mc.getEntityRenderDispatcher().distanceToSqr(drop),
                drop.hasCustomName() || mc.shouldEntityAppearGlowing(drop) || drop.getItem().hasFoil())) {
            Profile.count("dropsSkipped");
            ci.cancel();
        }
    }
}
