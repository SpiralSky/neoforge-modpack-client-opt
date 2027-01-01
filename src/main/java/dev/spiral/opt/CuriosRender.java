package dev.spiral.opt;

import dev.spiral.opt.mixin.CuriosRendererAccessor;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.client.ICurioRenderer;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

public final class CuriosRender {
    public static <T extends LivingEntity, M extends EntityModel<T>> void render(
            RenderLayerParent<T,M> renderLayerParent,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            T livingEntity,
            float limbSwing,
            float limbSwingAmount,
            float partialTicks,
            float ageInTicks,
            float netHeadYaw,
            float headPitch) {
        Map<Item, ICurioRenderer> renderers = CuriosRendererAccessor.opt$getRenderers();
        Optional<ICuriosItemHandler> opt = CuriosApi.getCuriosInventory(livingEntity);
        if (opt.isEmpty()) {
            return;
        }

        ICuriosItemHandler handler = opt.get();
        Map<String, ICurioStacksHandler> curios = handler.getCurios();
        if (curios.isEmpty()) {
            return;
        }

        boolean pushed = false;
        for (Map.Entry<String, ICurioStacksHandler> entry : curios.entrySet()) {
            String id = entry.getKey();
            ICurioStacksHandler stacksHandler = entry.getValue();
            IDynamicStackHandler stackHandler = stacksHandler.getStacks();
            IDynamicStackHandler cosmeticHandler = stacksHandler.getCosmeticStacks();

            for (int i = 0; i < stackHandler.getSlots(); i++) {
                ItemStack stack = cosmeticHandler.getStackInSlot(i);
                boolean cosmetic = true;
                var renders = stacksHandler.getRenders();
                boolean visible = renders.size() > i && renders.get(i);
                if (stack.isEmpty() && visible) {
                    stack = stackHandler.getStackInSlot(i);
                    cosmetic = false;
                }
                if (stack.isEmpty()) continue;

                ICurioRenderer renderer = renderers.get(stack.getItem());
                if (renderer == null) {
                    continue;
                }

                if (!pushed) {
                    poseStack.pushPose();
                    pushed = true;
                }
                SlotContext slotContext = new SlotContext(id, livingEntity, i, cosmetic, visible);
                renderer.render(
                    stack, slotContext, poseStack, renderLayerParent,
                    buffer, packedLight, limbSwing, limbSwingAmount,
                    partialTicks, ageInTicks, netHeadYaw, headPitch
                );
            }
        }
        if (pushed) {
            poseStack.popPose();
        }
    }
}
