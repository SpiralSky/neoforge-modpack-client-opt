package dev.spiral.opt.mixin;

import dev.spiral.opt.*;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.*;

@Mixin(ClientLevel.class)
abstract class LevelIndex implements Pipeline.Indexed {
    @Unique private final Presence opt$index = new Presence();
    @Override public Presence opt$presence() { return opt$index; }
}
