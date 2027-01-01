package dev.spiral.opt.mixin;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import dev.spiral.opt.Retained;
import org.spongepowered.asm.mixin.*;

@Mixin(ByteBufferBuilder.class)
abstract class PackedStorage implements Retained.Storage {
    @Shadow long pointer;
    @Shadow private int writeOffset;
    public long opt$address() { return pointer; }
    public int opt$end() { return writeOffset; }
}
