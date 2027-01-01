package dev.spiral.probe.mixin;

import dev.spiral.probe.WorldProbe;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class Motion {
    @Shadow protected abstract void setRotation(float yaw,float pitch);
    @Shadow protected abstract void setPosition(double x,double y,double z);
    @Inject(method="setup",at=@At("RETURN"))
    private void probe$move(CallbackInfo ci) {
        float t=WorldProbe.travel;
        if (t==0) return;
        Camera camera=(Camera)(Object)this;
        var p=camera.getPosition();
        setPosition(p.x+2*t,p.y+0.5*t,p.z+t);
        setRotation(camera.getYRot()+12*t,camera.getXRot()-5*t);
    }
}
