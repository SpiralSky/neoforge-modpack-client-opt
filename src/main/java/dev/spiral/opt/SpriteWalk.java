package dev.spiral.opt;

import net.caffeinemc.mods.sodium.api.texture.SpriteUtil;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;

/** Implemented only by a verified ChunkRenderList. Never retain the backing array. */
public interface SpriteWalk {
    int opt$spriteCount();
    byte[] opt$spriteIndices();

    static boolean tick(ChunkRenderList list, RenderRegion region) {
        if (list.getClass()!=ChunkRenderList.class || !(list instanceof SpriteWalk view)) return false;
        int count=view.opt$spriteCount();
        if (count==0) return true;
        byte[] ids=view.opt$spriteIndices();
        if (HotCaches.COUNT) HotCaches.spriteLists++;
        for (int i=0;i<count;i++) {
            var section=region.getSection(Byte.toUnsignedInt(ids[i]));
            if (section==null) continue;
            var sprites=section.getAnimatedSprites();
            if (sprites!=null)
                for (var sprite:sprites) SpriteUtil.INSTANCE.markSpriteActive(sprite);
        }
        return true;
    }
}
