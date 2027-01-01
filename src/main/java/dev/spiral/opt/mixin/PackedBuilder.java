package dev.spiral.opt.mixin;

import com.mojang.blaze3d.vertex.*;
import dev.spiral.opt.Retained;
import org.spongepowered.asm.mixin.*;

@Mixin(BufferBuilder.class)
abstract class PackedBuilder implements Retained.Writer {
    @Shadow @Final private ByteBufferBuilder buffer;
    @Shadow @Final private VertexFormat format;
    @Shadow @Final private VertexFormat.Mode mode;
    @Shadow private int vertices;
    @Shadow private long vertexPointer;
    public long opt$reserve(int count) {
        long address=buffer.reserve(36*count);
        vertices+=count;
        vertexPointer=address+36L*(count-1);
        return address;
    }
    @Shadow private int elementsToFill;
    @Shadow private boolean building;
    public int opt$count() { return vertices; }
    public Retained.Storage opt$storage() {
        return building && elementsToFill==0 && mode==VertexFormat.Mode.QUADS
            && format==DefaultVertexFormat.NEW_ENTITY && format.getVertexSize()==36
            && buffer instanceof Retained.Storage s ? s : null;
    }
}
