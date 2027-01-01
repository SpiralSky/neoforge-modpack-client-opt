package dev.spiral.opt;

/** Preserve Sodium's right-associated scalar evaluation, even for signed zero. */
final class Positions {
    static float finish(float x,float y,float xx,float yy,float zTerm) {
        return xx*x+(yy*y+zTerm);
    }
    static boolean sameDepth(float a,float b) {
        return Float.floatToRawIntBits(a)==Float.floatToRawIntBits(b);
    }
}
