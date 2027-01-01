package dev.spiral.opt.mixin;

import dev.spiral.opt.RenderWork;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="xaero.common.core.XaeroMinimapCore", remap=false)
abstract class WaypointView {
    @Shadow public static Matrix4f waypointModelView;

    /**
     * @author Spiral
     * @reason Copy every event's matrix without writing identity first.
     */
    @Overwrite public static void onWorldModelViewMatrix(Matrix4f view) {
        RenderWork.view(waypointModelView, view);
    }
}
