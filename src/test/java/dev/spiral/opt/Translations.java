package dev.spiral.opt;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Factor an entire sequential quad batch into identical translated runs.
 * Require the same float rounding and every non-position byte, including light. */
final class Translations {
    static final int MAX=32;
    static float[] factor(ByteBuffer data) {
        int stride=RetainedScene.STRIDE;
        var v=data.slice().order(ByteOrder.nativeOrder());
        if (v.remaining()%(stride*4)!=0) return null;
        int quads=v.remaining()/(stride*4);
        outer: for (int count=Math.min(MAX,quads);count>=2;count--) {
            if (quads%count!=0) continue;
            int span=v.remaining()/count;
            if (v.getLong(12)!=v.getLong(span+12)) continue;
            float[] offsets=new float[count*3];
            for (int i=1;i<count;i++) {
                for (int c=0;c<3;c++) {
                    float delta=v.getFloat(i*span+c*4)-v.getFloat(c*4);
                    if (!Float.isFinite(delta)) continue outer;
                    offsets[3*i+c]=delta;
                }
                for (int p=0;p<span;p+=stride) {
                    int q=p+i*span;
                    for (int c=0;c<3;c++) {
                        float x=v.getFloat(p+c*4)+offsets[3*i+c];
                        if (!Float.isFinite(x) || Float.floatToRawIntBits(x)!=v.getInt(q+c*4)) continue outer;
                    }
                    for (int b=12;b<stride;b+=8)
                        if (v.getLong(p+b)!=v.getLong(q+b)) continue outer;
                }
            }
            return offsets;
        }
        return null;
    }
}
