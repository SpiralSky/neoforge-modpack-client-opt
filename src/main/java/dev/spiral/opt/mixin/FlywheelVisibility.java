package dev.spiral.opt.mixin;

import dev.spiral.opt.FrameVisibility;
import org.joml.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets="dev.engine_room.flywheel.impl.visualization.VisualizationManagerImpl$LateInit",remap=false)
abstract class FlywheelVisibility {
    @Redirect(method="createVisualFrameContext",at=@At(value="NEW",target="org/joml/FrustumIntersection"))
    private FrustumIntersection opt$translated(Matrix4fc view) {
        return FrameVisibility.translated(view);
    }
}
