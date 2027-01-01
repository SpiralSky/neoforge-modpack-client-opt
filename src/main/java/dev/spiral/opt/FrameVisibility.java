package dev.spiral.opt;

import org.joml.*;

/** A prepared camera, never a global frame number (nested render passes can differ). */
public final class FrameVisibility {
    private static final ThreadLocal<Queries> CURRENT = new ThreadLocal<>();
    private final double x,y,z;
    private final FrustumIntersection planes;

    private FrameVisibility(Matrix4fc matrix,double x,double y,double z) {
        planes = new FrustumIntersection(matrix);
        this.x=x;
        this.y=y;
        this.z=z;
    }

    public static Queries prepare(FrustumIntersection source, Matrix4fc matrix,double x,double y,double z) {
        var q = new Queries(source,new FrameVisibility(matrix,x,y,z));
        CURRENT.set(q);
        return q;
    }

    // No world, entity, camera or mod references. One bounded memo per rendering thread.
    public static final class Queries {
        private final long owner=Thread.currentThread().threadId();
        private final FrustumIntersection source;
        private final FrameVisibility frame;
        private float x0,y0,z0,x1,y1,z1;
        private boolean visible;
        private Queries(FrustumIntersection source,FrameVisibility frame) {
            this.source=source;
            this.frame=frame;
            x0=Float.NaN;
        }
        private boolean test(int adapter,float a,float b,float c,float d,float e,float f) {
            if (x0==a && y0==b && z0==c && x1==d && y1==e && z1==f) {
                if (HotCaches.COUNT) HotCaches.Structural.hit(adapter);
                return visible;
            }
            x0=a; y0=b; z0=c; x1=d; y1=e; z1=f;
            return visible=frame.planes.testAab(a,b,c,d,e,f);
        }
    }

    /** For listeners holding the matching camera. Never infer a frame from thread alone. */
    public interface Camera {
        FrameVisibility opt$snapshot();
    }

    public boolean visible(double a,double b,double c,double d,double e,double f) {
        return planes.testAab((float)(a-x),(float)(b-y),(float)(c-z),
                              (float)(d-x),(float)(e-y),(float)(f-z));
    }

    public static FrameVisibility snapshot(Queries q) { return q==null ? null : q.frame; }

    public static Queries current() { return CURRENT.get(); }

    public static boolean test(Queries q,FrustumIntersection source,float a,float b,float c,float d,float e,float f) {
        if (q == null || q.source != source || q.owner!=Thread.currentThread().threadId()) return source.testAab(a,b,c,d,e,f);
        return q.test(3,a,b,c,d,e,f);
    }

    public static boolean sodium(Queries q,FrustumIntersection source,float a,float b,float c,float d,float e,float f) {
        if (q == null || q.source != source || q.owner!=Thread.currentThread().threadId()) return source.testAab(a,b,c,d,e,f);
        return q.test(4,a,b,c,d,e,f);
    }

    // Flywheel translates the projection into render-origin space and asks sphere
    // questions on worker threads. Never substitute a vanilla camera-space box.
    public static FrustumIntersection translated(Matrix4fc matrix) {
        return new Control(matrix);
    }

    public static FrustumIntersection numbered(Matrix4fc matrix) {
        return new Translated(matrix);
    }

    private static final class LegacySphere {
        Object generation;
        float x,y,z,radius;
        private boolean visible;
    }

    private static final class Control extends FrustumIntersection {
        private static final ThreadLocal<LegacySphere> LAST = ThreadLocal.withInitial(LegacySphere::new);
        private Object generation = new Object();

        Control(Matrix4fc view) { super(view); }

        @Override public FrustumIntersection set(Matrix4fc view,boolean normalize) {
            super.set(view,normalize);
            generation = new Object();
            return this;
        }

        @Override public boolean testSphere(float x,float y,float z,float radius) {
            LegacySphere s = LAST.get();
            if (s.generation==generation && s.x==x && s.y==y && s.z==z && s.radius==radius) {
                if (HotCaches.COUNT) HotCaches.Structural.hit(5);
                return s.visible;
            }
            s.generation=generation;
            s.x=x; s.y=y; s.z=z; s.radius=radius;
            return s.visible=super.testSphere(x,y,z,radius);
        }
    }

    private static final class Sphere {
        Translated owner;
        long generation;
        float x,y,z,radius;
        private boolean visible;
    }

    private static final class Translated extends FrustumIntersection {
        // Flywheel can create a frustum every frame. Keep only the last one per worker.
        private static final ThreadLocal<Sphere> LAST = ThreadLocal.withInitial(Sphere::new);
        private volatile long generation;

        Translated(Matrix4fc view) { super(view); }

        @Override public FrustumIntersection set(Matrix4fc view,boolean normalize) {
            super.set(view,normalize);
            generation++;
            return this;
        }

        @Override public boolean testSphere(float x,float y,float z,float radius) {
            Sphere s = LAST.get();
            long version = generation;
            if (s.owner==this && s.generation==version && s.x==x && s.y==y && s.z==z && s.radius==radius) {
                if (HotCaches.COUNT) HotCaches.Structural.hit(5);
                return s.visible;
            }
            s.owner=this; s.generation=version;
            s.x=x; s.y=y; s.z=z; s.radius=radius;
            return s.visible=super.testSphere(x,y,z,radius);
        }
    }
}
