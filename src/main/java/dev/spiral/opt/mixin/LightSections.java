package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.spiral.opt.AsyncMapLight;
import dev.spiral.opt.HotCaches;
import java.util.*;
import net.minecraft.client.multiplayer.*;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class LightSections {
    @Shadow private ClientLevel level;

    @ModifyExpressionValue(method="handleLevelChunkWithLight",at=@At(value="INVOKE",
        target="Lnet/minecraft/network/protocol/game/ClientboundLevelChunkWithLightPacket;getLightData()Lnet/minecraft/network/protocol/game/ClientboundLightUpdatePacketData;"))
    private ClientboundLightUpdatePacketData opt$chunk(ClientboundLightUpdatePacketData data) {
        return opt$prepare(data);
    }

    @ModifyExpressionValue(method="handleLightUpdatePacket",at=@At(value="INVOKE",
        target="Lnet/minecraft/network/protocol/game/ClientboundLightUpdatePacket;getLightData()Lnet/minecraft/network/protocol/game/ClientboundLightUpdatePacketData;"))
    private ClientboundLightUpdatePacketData opt$update(ClientboundLightUpdatePacketData data) {
        return opt$prepare(data);
    }

    @Unique private static ClientboundLightUpdatePacketData opt$prepare(ClientboundLightUpdatePacketData data) {
        opt$offer(data.getSkyYMask(),data.getEmptySkyYMask());
        opt$offer(data.getBlockYMask(),data.getEmptyBlockYMask());
        return data;
    }

    @Unique private static long opt$bits(BitSet mask) {
        return mask.isEmpty() ? 0 : mask.toLongArray()[0];
    }

    @Unique private static void opt$offer(BitSet present,BitSet empty) {
        if (present.length()<=64 && empty.length()<=64)
            AsyncMapLight.shared().offerLight(opt$bits(present),opt$bits(empty));
    }

    @Inject(method="readSectionList",at=@At("HEAD"),cancellable=true)
    private void opt$apply(int x,int z,LevelLightEngine engine,LightLayer layer,BitSet present,
                           BitSet empty,Iterator<byte[]> updates,CallbackInfo ci) {
        if (present.length()>64 || empty.length()>64) return;
        var plan = AsyncMapLight.shared().light(opt$bits(present),opt$bits(empty));
        if (plan == null) return;
        if (HotCaches.COUNT) HotCaches.Structural.hit(2);
        for (int i=0; i<plan.size() && plan.section(i)<engine.getLightSectionCount(); i++) {
            int y = engine.getMinLightSection()+plan.section(i);
            engine.queueSectionData(layer,SectionPos.of(x,y,z),
                plan.present(i) ? new DataLayer(updates.next().clone()) : new DataLayer());
            level.setSectionDirtyWithNeighbors(x,y,z);
        }
        ci.cancel();
    }
}
