package dev.spiral.opt.mixin;

import com.google.gson.*;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.spiral.opt.JsonStore;
import java.io.Reader;
import net.minecraft.util.GsonHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(net.minecraft.client.renderer.block.model.BlockModel.class)
abstract class ModelJson {
    @WrapOperation(method="fromStream", require=0, at=@At(value="INVOKE",
        target="Lnet/minecraft/util/GsonHelper;fromJson(Lcom/google/gson/Gson;Ljava/io/Reader;Ljava/lang/Class;)Ljava/lang/Object;"))
    private static Object opt$model(Gson gson, Reader reader, Class<?> type, Operation<Object> original) {
        if (!JsonStore.enabled()) return original.call(gson,reader,type);
        return gson.fromJson(JsonStore.parse(reader,GsonHelper::parse),type);
    }
}
