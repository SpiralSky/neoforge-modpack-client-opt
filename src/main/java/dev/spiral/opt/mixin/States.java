package dev.spiral.opt.mixin;

import com.google.gson.*;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.spiral.opt.JsonStore;
import java.io.Reader;
import net.minecraft.util.GsonHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(net.minecraft.client.resources.model.ModelManager.class)
abstract class States {
    @WrapOperation(method="lambda$loadBlockStates$12", require=0, at=@At(value="INVOKE",
        target="Lnet/minecraft/util/GsonHelper;parse(Ljava/io/Reader;)Lcom/google/gson/JsonObject;"))
    private static JsonObject opt$json(Reader reader, Operation<JsonObject> original) {
        return JsonStore.parse(reader, r -> original.call(r));
    }
}
