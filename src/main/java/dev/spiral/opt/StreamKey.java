package dev.spiral.opt;

import java.nio.ByteBuffer;

/** Cheap rejection only. Never substitute a fingerprint for exact equality. */
final class StreamKey {
    static int sample(ByteBuffer v,ByteBuffer i) {
        int p=v.position(),end=v.limit();
        int h=31*v.remaining()+v.getInt(p);
        h=31*h+v.getInt(p+4);
        h=31*h+v.getInt(p+8);
        h=31*h+v.getInt(p+(v.remaining()>>1));
        h=31*h+v.getInt(end-36);
        h=31*h+v.getInt(end-4);
        if (i!=null && i.remaining()>=4) h=31*h+i.getInt(i.limit()-4);
        return h^(h>>>16);
    }
    static boolean same(ByteBuffer a,ByteBuffer b,ByteBuffer v,ByteBuffer i) {
        return a.equals(v) && (b==null ? i==null : b.equals(i));
    }
}
